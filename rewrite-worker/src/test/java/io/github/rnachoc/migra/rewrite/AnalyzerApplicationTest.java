package io.github.rnachoc.migra.rewrite;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Runs both commands over a small application and checks the reports as another program would read them.
 *
 * @author Ignacio Rodriguez Caro
 */
class AnalyzerApplicationTest {

    private static final String OSV_REPORT = """
            {"results":[{"packages":[{"package":{"name":"log4j:log4j","version":"1.2.17"},
              "groups":[{"ids":["GHSA-1"],"aliases":["CVE-1"],"max_severity":"9.8"}],
              "vulnerabilities":[{"id":"GHSA-1","database_specific":{"severity":"CRITICAL"}}]}]}]}""";

    @TempDir
    private static Path directory;
    private static LegacyApp app;
    private static JsonNode inventory;
    private static JsonNode plan;

    /** Builds the application and analyzes it once. */
    @BeforeAll
    static void analyze() throws IOException {
        app = new LegacyApp(directory);
        Path output = report("out");
        inventory = json(output.resolve("inventory.json"));
        plan = json(output.resolve("plan.json"));
    }

    /** Runs the report command and returns the directory with its files. */
    private static Path report(String name) throws IOException {
        Path osv = Files.writeString(directory.resolve("osv.json"), OSV_REPORT);
        Path output = Files.createDirectories(directory.resolve(name));
        AnalyzerApplication.run(List.of("report", app.directory().toString(), app.repository().toString(),
                osv.toString(), "0123", output.toString()));
        return output;
    }

    /** Reads a report. */
    private static JsonNode json(Path file) throws IOException {
        return JsonMapper.builder().build().readTree(Files.readAllBytes(file));
    }

    /** Returns the findings of one kind as {@code file:line subject step}, in the order of the report. */
    private static List<String> findings(String kind) {
        List<String> found = new ArrayList<>();
        for (JsonNode finding : inventory.path("findings")) {
            if (kind.equals(finding.path("kind").asString())) {
                String file = finding.path("file").asString();
                found.add(file.substring(file.lastIndexOf('/') + 1) + ":" + finding.path("line").asInt(0) + " "
                        + finding.path("subject").asString() + " " + finding.path("step").asString());
            }
        }
        return found;
    }

    /** Returns the element of a list whose field has a value. */
    private static JsonNode entry(JsonNode list, String field, String value) {
        for (JsonNode node : list) {
            if (value.equals(node.path(field).asString())) {
                return node;
            }
        }
        throw new AssertionError("no " + field + " " + value + " in " + list);
    }

    /**
     * The removed class is found in the main code. Its test gets the same class from a library, so there it is not
     * missing.
     */
    @Test
    void findsRemovedApis() {
        assertEquals(List.of("Jobs.java:6 javax.xml.bind.JAXBContext java-11",
                "Jobs.java:36 java.lang.Thread.destroy() java-11"), findings("removed-jdk-api"));
    }

    /** What the tools of the JDK report gets the line of the source. */
    @Test
    void addsWhatTheJdkToolsFind() {
        assertEquals(List.of("Jobs.java:30 sun.misc.BASE64Encoder java-11"), findings("internal-jdk-api"));
        assertEquals(List.of("Jobs.java:33 java.lang.System.getSecurityManager java-25"),
                findings("deprecated-for-removal"));
    }

    /** Changes of behavior lead to the step with the release that brings them. */
    @Test
    void findsChangesOfBehavior() {
        assertEquals(List.of("Jobs.java:9 java.lang.String.getBytes() java-25"), findings("default-charset"));
        assertEquals(List.of("Jobs.java:12 java.text.SimpleDateFormat.<init>(java.lang.String) java-11"),
                findings("locale-data"));
        assertEquals(List.of("Jobs.java:15 javax.script.ScriptEngineManager.getEngineByName(java.lang.String) java-17"),
                findings("script-engine"));
    }

    /** Reflection counts when it opens a JDK class or when nobody can tell. Opening a class of the application is fine. */
    @Test
    void findsReflectionThatTheJdkMayBlock() {
        assertEquals(List.of("Jobs.java:18 java.util.ArrayList java-17", "Jobs.java:21 java.util.HashMap java-17",
                "Jobs.java:24 java.lang.reflect.Field.setAccessible java-17",
                "Jobs.java:27 java.lang.reflect.Method.setAccessible java-17"), findings("deep-reflection"));
    }

    /** Names in strings and in configuration files are found with their line. */
    @Test
    void findsNamesInTexts() {
        assertEquals(Set.of("Jobs.java:39 org.apache.log4j.Priority log4j-2",
                "log4j.properties:2 org.apache.log4j.Logger log4j-2",
                "web.xml:3 javax.servlet.jsp.jstl.fmt.locale boot-3.5", "web.xml:4 javax.xml.bind.JAXBContext boot-3.5"),
                new TreeSet<>(findings("name-in-text")));
    }

    /** Every package that moves has the files that use it. */
    @Test
    void listsPackagesWithTheirFiles() {
        List<String> uses = new ArrayList<>();
        inventory.path("packages").forEach(use -> uses.add(use.path("package_name").asString() + " "
                + use.path("module").asString() + " " + use.path("test").asBoolean() + " " + use.path("files").size()));

        assertEquals(List.of("javax.servlet web false 1", "javax.xml.bind core false 1", "javax.xml.bind core true 1",
                "org.apache.log4j core false 1", "org.junit core true 1"), uses);
    }

    /** Modules have their Java release, their number of classes and their risk. */
    @Test
    void describesModules() {
        JsonNode core = entry(inventory.path("modules"), "path", "core");
        JsonNode root = entry(inventory.path("modules"), "path", ".");

        assertEquals(8, inventory.path("java").asInt());
        assertEquals(8, core.path("java").asInt());
        assertEquals(1, core.path("main_classes").asInt());
        assertEquals(1, core.path("test_classes").asInt());
        assertEquals("high", core.path("risk").path("level").asString());
        assertEquals(4, core.path("risk").path("findings").path("deep-reflection").asInt());
        assertFalse(root.has("java"));
        assertEquals("low", root.path("risk").path("level").asString());
    }

    /** A library says who declares it, who brings it, what it uses and which vulnerabilities it has. */
    @Test
    void describesLibraries() {
        JsonNode log4j = entry(inventory.path("libraries"), "artifact", "log4j:log4j:1.2.17");
        JsonNode servlet = entry(inventory.path("libraries"), "artifact", "javax.servlet:servlet-api:2.5");

        assertEquals("[\"core\",\"web\"]", log4j.path("used_in").toString());
        assertEquals("[\"core\"]", log4j.path("declared_in").toString());
        assertEquals("[\"g:core:1\"]", log4j.path("brought_by").toString());
        assertEquals("[\"GHSA-1\"]", log4j.path("advisories").toString());
        assertEquals("[\"javax.servlet\"]", servlet.path("java_ee_packages").toString());
        assertEquals("provided", servlet.path("scope").asString());
        assertEquals(5, inventory.path("libraries").size());
        assertEquals(1, inventory.path("advisories").path("by_severity").path("CRITICAL").asInt());
        assertEquals("0123", inventory.path("advisories").path("database").asString());
    }

    /** Configuration files say what they are. One that names no class and is not XML is left out. */
    @Test
    void describesConfiguration() {
        JsonNode web = entry(inventory.path("config_files"), "file", "web/src/main/webapp/WEB-INF/web.xml");

        assertEquals("web-app", web.path("kind").asString());
        assertEquals("2.5", web.path("version").asString());
        assertEquals(1, web.path("app_classes").asInt());
        assertEquals("[\"javax.xml.bind.JAXBContext\"]", web.path("library_classes").toString());
        assertEquals(2, inventory.path("config_files").size());
    }

    /** What could not be looked at is in the report. */
    @Test
    void saysWhatItSkipped() {
        List<String> skipped = new ArrayList<>();
        inventory.path("skipped").forEach(entry -> skipped.add(entry.path("what").asString()));

        assertEquals(List.of("org.springframework:spring-core:4.3.30.RELEASE", "web/src/main/resources/large.xml"),
                skipped);
    }

    /** The plan has the steps in order, each with its modules and findings, and says why the others are not needed. */
    @Test
    void writesThePlan() {
        List<String> steps = new ArrayList<>();
        plan.path("steps").forEach(step -> steps.add(step.path("order").asInt() + " " + step.path("id").asString()));
        JsonNode java11 = entry(plan.path("steps"), "id", "java-11");

        assertEquals(List.of("1 build-plugins", "2 log4j-2", "3 spring-5.3", "4 junit-5", "5 boot-2.7", "6 java-11",
                "7 java-17", "8 boot-3.5", "9 boot-4.0", "10 java-25", "11 boot-4.2"), steps);
        assertEquals(8, java11.path("java_before").asInt());
        assertEquals(11, java11.path("java_after").asInt());
        assertEquals("[\"core\",\"web\"]", java11.path("modules").toString());
        assertEquals("{\"compiler\":3,\"tests\":1}", java11.path("findings").toString());
        assertEquals("compiled for Java 8", java11.path("reason").asString());
        assertEquals("no module declares or uses joda-time:joda-time",
                entry(plan.path("not_needed"), "id", "java-time").path("reason").asString());
    }

    /** Every finding belongs to a step of the plan, so none is forgotten. */
    @Test
    void everyFindingHasAStep() {
        Set<String> planned = new TreeSet<>();
        plan.path("steps").forEach(step -> planned.add(step.path("id").asString()));

        inventory.path("findings").forEach(finding ->
                assertTrue(planned.contains(finding.path("step").asString()), finding.toString()));
        inventory.path("packages").forEach(use ->
                assertTrue(planned.contains(use.path("step").asString()), use.toString()));
    }

    /** The reports carry names and lines, and no source code. */
    @Test
    void carriesNoSourceCode() {
        String text = inventory.toString() + plan;

        assertFalse(text.contains("dd MMM"));
        assertFalse(text.contains("return"));
    }

    /** Two runs give the same bytes. */
    @Test
    void isRepeatable() throws IOException {
        Path again = report("again");

        for (String name : List.of("inventory.json", "plan.json")) {
            assertArrayEquals(Files.readAllBytes(directory.resolve("out").resolve(name)),
                    Files.readAllBytes(again.resolve(name)));
        }
    }

    /** The list for the scanner has the libraries and not the modules of the application. */
    @Test
    void writesThePackagesToScan() throws IOException {
        Path file = directory.resolve("packages.json");

        AnalyzerApplication.run(List.of("packages", app.directory().toString(), file.toString()));

        String text = Files.readString(file);
        assertTrue(text.contains("\"log4j:log4j\""));
        assertFalse(text.contains("g:core"));
    }

    /** Wrong arguments give the usage. */
    @Test
    void refusesWrongArguments() {
        for (List<String> arguments : List.of(List.<String>of(), List.of("packages"), List.of("other", "a", "b"))) {
            String message = assertThrows(AnalysisException.class, () -> AnalyzerApplication.run(arguments))
                    .getMessage();
            assertTrue(message.startsWith("usage:"));
        }
    }

    /** An application that was not built is an error and not an application without findings. */
    @Test
    void refusesAnApplicationThatIsNotBuilt(@TempDir Path other) throws IOException {
        Sources.write(other, "app/pom.xml", "<project/>");
        Sources.write(other, "app/target/migra-tree.json", "{}");
        Sources.write(other, "app/target/migra-effective-pom.xml", """
                <project><groupId>g</groupId><artifactId>a</artifactId><build>
                <sourceDirectory>/workspace/src</sourceDirectory><testSourceDirectory>/workspace/test</testSourceDirectory>
                <outputDirectory>/workspace/target/classes</outputDirectory>
                <testOutputDirectory>/workspace/target/test-classes</testOutputDirectory>
                <directory>/workspace/target</directory></build></project>""");
        Path osv = Sources.write(other, "osv.json", OSV_REPORT);

        String message = assertThrows(AnalysisException.class, () -> AnalyzerApplication.run(List.of("report",
                other.resolve("app").toString(), other.toString(), osv.toString(), "0123", other.toString())))
                .getMessage();
        assertTrue(message.contains("no compiled classes"));
    }

    /** A class whose source is not there is reported with its class file. */
    @Test
    void namesTheClassFileWithoutASource(@TempDir Path other) throws IOException {
        LegacyApp generated = new LegacyApp(other);
        generated.deleteFilterSource();
        Path osv = Sources.write(other, "osv.json", OSV_REPORT);

        AnalyzerApplication.run(List.of("report", generated.directory().toString(), generated.repository().toString(),
                osv.toString(), "0123", other.toString()));

        assertEquals("[\"web/target/classes/com/example/web/LogFilter.class\"]", entry(
                json(other.resolve("inventory.json")).path("packages"), "package_name", "javax.servlet")
                .path("files").toString());
    }
}
