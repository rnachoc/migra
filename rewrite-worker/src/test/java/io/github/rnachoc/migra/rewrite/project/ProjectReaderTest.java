package io.github.rnachoc.migra.rewrite.project;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.rnachoc.migra.rewrite.AnalysisException;
import io.github.rnachoc.migra.rewrite.Sources;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Checks how the modules of an application are read from the files that Maven writes.
 *
 * @author Ignacio Rodriguez Caro
 */
class ProjectReaderTest {

    private static final String EMPTY_TREE = "{\"groupId\":\"g\",\"artifactId\":\"a\"}";

    @TempDir
    private Path app;

    /** Returns a project of an effective POM whose directory is the given one. */
    private static String project(String artifact, String directory) {
        return """
                <project xmlns="http://maven.apache.org/POM/4.0.0"><groupId>g</groupId><artifactId>%1$s</artifactId>
                  <packaging>war</packaging>
                  <build><sourceDirectory>%2$s/src/main/java</sourceDirectory>
                    <testSourceDirectory>%2$s/src/test/java</testSourceDirectory>
                    <outputDirectory>%2$s/target/classes</outputDirectory>
                    <testOutputDirectory>%2$s/target/test-classes</testOutputDirectory>
                    <directory>%2$s/target</directory>
                    <plugins>
                      <plugin><artifactId>maven-war-plugin</artifactId><version> 3.0.0 </version></plugin>
                      <plugin><groupId>org.jacoco</groupId><artifactId>jacoco-maven-plugin</artifactId><version>0.8.6</version></plugin>
                      <plugin><artifactId>no-version</artifactId></plugin>
                    </plugins></build></project>""".formatted(artifact, directory);
    }

    /** Writes the files of one module. */
    private void module(String path, String tree) throws IOException {
        Sources.write(app, path + "/pom.xml", "<project/>");
        Sources.write(app, path + "/" + ProjectReader.DEPENDENCY_TREE, tree);
    }

    /** Writes the effective POM and reads the application. */
    private List<AppModule> read(String effectivePom) throws IOException {
        Sources.write(app, ProjectReader.EFFECTIVE_POM, effectivePom);
        return new ProjectReader(app, "/workspace").read();
    }

    /** An application with several modules gives one entry for each, with paths of this machine. */
    @Test
    void readsEveryModule() throws IOException {
        module(".", EMPTY_TREE);
        module("web", EMPTY_TREE);

        List<AppModule> modules = read("<projects>" + project("web", "/workspace/web") + project("root", "/workspace")
                + "</projects>");

        assertEquals(List.of(".", "web"), modules.stream().map(AppModule::path).toList());
        AppModule web = modules.getLast();
        assertEquals("g:web", web.key());
        assertEquals("war", web.packaging());
        assertEquals(app.resolve("web/target/classes"), web.classes());
        assertEquals(Map.of("org.apache.maven.plugins:maven-war-plugin", "3.0.0",
                "org.jacoco:jacoco-maven-plugin", "0.8.6"), web.plugins());
        assertEquals("web/src/A.java", web.relative(app.resolve("web/src/A.java")));
        assertEquals("src/A.java", modules.getFirst().relative(app.resolve("src/A.java")));
    }

    /** An application with one module has a different root element. */
    @Test
    void readsASingleModule() throws IOException {
        module(".", EMPTY_TREE);

        assertEquals("g:root", read(project("root", "/workspace")).getFirst().key());
    }

    /** The POM can keep configuration outside {@code src}. What is not only configuration is named and not read. */
    @Test
    void findsTheConfigurationThatThePomNames() throws IOException {
        module(".", EMPTY_TREE);
        module("web", EMPTY_TREE);
        String pom = project("web", "/workspace/web")
                .replace("<version> 3.0.0 </version>", """
                        <version>3.0.0</version><configuration>
                        <warSourceDirectory>WebContent</warSourceDirectory>
                        <webResources><resource><directory>/workspace/web/pages</directory></resource></webResources>
                        </configuration>""")
                .replace("<plugins>", """
                        <resources><resource><directory>/workspace/web/src/main/resources</directory></resource>
                        <resource><directory>/workspace/common</directory></resource>
                        <resource><directory>/workspace/web</directory></resource>
                        <resource><directory>/workspace/../licence</directory></resource></resources>
                        <testResources><testResource><directory>/workspace/web/fixtures</directory></testResource>
                        <testResource><directory>/other</directory></testResource></testResources>
                        <plugins>""");

        AppModule web = read(pom).getFirst();

        assertEquals(List.of("web/src/main", "common", "web/WebContent", "web/pages"),
                web.configuration().main().stream().map(web::relative).toList());
        assertEquals(List.of("web/src/test", "web/fixtures"),
                web.configuration().test().stream().map(web::relative).toList());
        assertEquals(List.of("/workspace/web", "/workspace/../licence", "/other"), web.configuration().unread());
    }

    /** A directory inside another one of the list is not read twice, whichever comes first. */
    @Test
    void keepsOnlyTheOutermostDirectories() {
        assertEquals(List.of(Path.of("b"), Path.of("a")), ConfigDirectories.outermost(
                List.of(Path.of("a/c"), Path.of("b"), Path.of("a"), Path.of("a/d"), Path.of("b"))));
    }

    /** The tree becomes a list where each entry knows what brings it. */
    @Test
    void readsTheDependencyTree() throws IOException {
        module(".", """
                {"groupId":"g","artifactId":"root","children":[
                  {"groupId":"x","artifactId":"direct","version":"1","type":"jar","scope":"compile","classifier":"","children":[
                    {"groupId":"x","artifactId":"brought","version":"2","type":"test-jar","scope":"test","classifier":"tests"}]}]}""");

        List<Dependency> found = read(project("root", "/workspace")).getFirst().dependencies();

        assertEquals("[x:direct:1, x:brought:2:tests@test-jar]",
                found.stream().map(Dependency::coordinates).toList().toString());
        assertTrue(found.getFirst().direct());
        assertFalse(found.getFirst().testOnly());
        assertEquals(found.getFirst().coordinates(), found.getLast().parent());
        assertTrue(found.getLast().testOnly());
        assertEquals(Path.of("m2/x/brought/2/brought-2-tests.jar"),
                found.getLast().coordinates().pathIn(Path.of("m2")));
        assertEquals(Path.of("m2/x/direct/1/direct-1.jar"), found.getFirst().coordinates().pathIn(Path.of("m2")));
    }

    /** The files come from a build of code nobody trusts, so a path that leaves the application is refused. */
    @ParameterizedTest
    @ValueSource(strings = {"/etc", "/workspace/../etc", "/workspace-other", "relative"})
    void refusesPathsOutsideTheApplication(String directory) throws IOException {
        module(".", EMPTY_TREE);

        assertThrows(AnalysisException.class, () -> read(project("root", directory)));
    }

    /** What is missing ends the analysis with a message that names it. */
    @Test
    void saysWhatIsMissing() throws IOException {
        Sources.write(app, "pom.xml", "<project/>");
        assertMessage("no dependency tree", project("root", "/workspace"));
        assertMessage("no build section", "<project><groupId>g</groupId></project>");
        assertMessage("has no artifactId", project("root", "/workspace").replace("artifactId>", "other>"));
        assertMessage("not well-formed", "<project>");
        Files.delete(app.resolve("pom.xml"));
        assertMessage("no pom.xml", project("root", "/workspace"));
    }

    /** Checks the message of the error that an effective POM gives. */
    private void assertMessage(String expected, String effectivePom) {
        String message = assertThrows(AnalysisException.class, () -> read(effectivePom)).getMessage();
        assertTrue(message.contains(expected), message);
    }

    /** A document cannot make the parser read another file. */
    @Test
    void neverReadsAnotherFile() throws IOException {
        Path secret = Sources.write(app, "secret.txt", "secret");
        Path file = Sources.write(app, "a.xml", "<!DOCTYPE a [<!ENTITY x SYSTEM \"" + secret.toUri()
                + "\">]><a>&x;</a>");

        assertFalse(SafeXml.parse(file).getDocumentElement().getTextContent().contains("secret"));
    }
}
