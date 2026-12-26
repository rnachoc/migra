package io.github.rnachoc.migra.rewrite.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.rnachoc.migra.rewrite.Sources;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * Checks how configuration files and pages are read.
 *
 * @author Ignacio Rodriguez Caro
 */
class ConfigReaderTest {

    @TempDir
    private Path directory;

    /** Writes one file and reads it. */
    private ConfigReader.ScannedFile scan(String name, String content) throws IOException {
        Sources.write(directory, name, content);
        List<ConfigReader.ScannedFile> files = new ConfigReader().read(directory).files();
        assertEquals(1, files.size());
        return files.getFirst();
    }

    /** The root element says what an XML file configures. */
    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            <beans xmlns="http://www.springframework.org/schema/beans"/>                                        | spring-beans
            <!DOCTYPE beans PUBLIC "-//SPRING//DTD BEAN 2.0//EN" "http://x.invalid/b.dtd"><beans/>              | spring-beans
            <beans xmlns="http://xmlns.jcp.org/xml/ns/javaee"/>                                                 | other
            <web-app version="2.5"/>                                                                            | web-app
            <persistence/>                                                                                      | persistence
            <hibernate-mapping/>                                                                                | hibernate-mapping
            <hibernate-configuration/>                                                                          | hibernate-configuration
            <taglib/>                                                                                           | tag-library
            <!DOCTYPE mapper PUBLIC "-//mybatis.org//DTD Mapper 3.0//EN" "http://x.invalid/m.dtd"><mapper/>     | mybatis-mapper
            <mapper/>                                                                                           | other
            <!DOCTYPE configuration PUBLIC "-//mybatis.org//DTD Config 3.0//EN" "http://x.invalid/c.dtd"><configuration/> | mybatis-config
            <configuration/>                                                                                    | logback
            <l:configuration xmlns:l="http://jakarta.apache.org/log4j/"/>                                       | log4j
            <Configuration/>                                                                                    | log4j2
            <anything/>                                                                                         | other
            <not closed                                                                                         | broken-xml
            """)
    void namesTheKindOfAnXmlFile(String content, String kind) throws IOException {
        assertEquals(kind, scan("file.xml", content).kind());
    }

    /** The version and the namespaces of the root element are kept, without the one of XML Schema. */
    @Test
    void readsVersionAndNamespaces() throws IOException {
        ConfigReader.ScannedFile file = scan("web.xml", """
                <web-app xmlns="http://java.sun.com/xml/ns/javaee" version="2.5"
                         xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance"/>""");

        assertEquals("2.5", file.version());
        assertEquals(List.of("http://java.sun.com/xml/ns/javaee"), file.namespaces());
    }

    /** Names keep their line, and a comment does not count nor move the lines below it. */
    @Test
    void leavesOutCommentsAndKeepsLines() throws IOException {
        ConfigReader.ScannedFile file = scan("page.jsp", """
                <%-- com.example.First
                     com.example.Second --%> <%@ page import="com.example.Third" %>
                <!-- <%= new com.example.Fourth() %> --><jsp:useBean class="com.example.Fifth"/>
                <%-- never closed com.example.Sixth
                """);

        assertEquals("jsp", file.kind());
        assertNull(file.version());
        assertEquals(List.of(new ConfigReader.NameUse(2, "com.example.Third"),
                new ConfigReader.NameUse(3, "com.example.Fourth"),
                new ConfigReader.NameUse(3, "com.example.Fifth")), file.names());
    }

    /** In a file that is always XML, an XML comment is a comment. */
    @Test
    void leavesOutCommentsOfXml() throws IOException {
        ConfigReader.ScannedFile file = scan("a.tagx", "<!-- com.example.First\n --><a b='com.example.Second'/>");

        assertEquals(List.of(new ConfigReader.NameUse(2, "com.example.Second")), file.names());
    }

    /** Bytes that are not in the encoding of the file, or an encoding that nobody knows, do not stop the analysis. */
    @Test
    void readsAFileWithABrokenEncoding() throws IOException {
        Files.write(directory.resolve("a.xml"),
                "<beans><!-- espa\u00f1ol --><a b='com.example.First'/></beans>".getBytes(StandardCharsets.ISO_8859_1));
        Sources.write(directory, "b.xml", "<?xml version='1.0' encoding='none-such'?><a b='com.example.Second'/>");

        List<ConfigReader.ScannedFile> files = new ConfigReader().read(directory).files();

        assertEquals(List.of("broken-xml", "broken-xml"), files.stream().map(ConfigReader.ScannedFile::kind).toList());
        assertEquals("com.example.First", files.getFirst().names().getFirst().name());
        assertEquals("com.example.Second", files.getLast().names().getFirst().name());
    }

    /** A symbolic link is not followed, and the report says so. */
    @Test
    void reportsSymbolicLinks() throws IOException {
        Path outside = Sources.write(directory, "outside/a.xml", "<a b='com.example.First'/>");
        Path root = Files.createDirectories(directory.resolve("root"));
        Path file = Files.createSymbolicLink(root.resolve("a.xml"), outside);
        Path link = Files.createSymbolicLink(root.resolve("b"), outside.getParent());

        ConfigReader.Scan scan = new ConfigReader().read(root);

        assertTrue(scan.files().isEmpty());
        assertEquals(List.of(file, link), scan.links());
        assertEquals(List.of(link), new ConfigReader().read(link).links());
    }

    /** The comments of a properties file do not count either. */
    @Test
    void leavesOutCommentsOfProperties() throws IOException {
        ConfigReader.ScannedFile file = scan("a.properties", """
                # com.example.First
                  ! com.example.Second
                key=com.example.Third
                """);

        assertEquals(List.of(new ConfigReader.NameUse(3, "com.example.Third")), file.names());
    }

    /** A service file has no extension, and its name is the one of an interface. */
    @Test
    void readsServiceFiles() throws IOException {
        ConfigReader.ScannedFile file = scan("META-INF/services/com.example.Api", "com.example.Implementation\n");

        assertEquals("service", file.kind());
        assertEquals(List.of(new ConfigReader.NameUse(1, "com.example.Implementation")), file.names());
    }

    /** Other files are not read, and a file that is too large is reported. */
    @Test
    void reportsWhatItDoesNotRead() throws IOException {
        Sources.write(directory, "script.js", "com.example.First");
        Path large = Sources.write(directory, "large.xml", " ".repeat(1_048_577));

        ConfigReader.Scan scan = new ConfigReader().read(directory);

        assertTrue(scan.files().isEmpty());
        assertEquals(List.of(large), scan.tooLarge());
    }

    /** A module without the directory has no files. */
    @Test
    void aMissingDirectoryHasNoFiles() {
        assertTrue(new ConfigReader().read(directory.resolve("missing")).files().isEmpty());
    }

    /** Files made to be slow are read in one pass. */
    @Test
    void readsHostileFilesOnce() throws IOException {
        Sources.write(directory, "a.jsp", "<!--".repeat(250_000));
        Sources.write(directory, "b.jsp", "<!---->".repeat(140_000));
        Sources.write(directory, "c.properties", " ".repeat(1_000_000));
        Files.writeString(directory.resolve("d.xml"), """
                <!DOCTYPE a [<!ENTITY a "aaaaaaaaaa"><!ENTITY b "&a;&a;&a;&a;&a;&a;&a;&a;&a;&a;">
                <!ENTITY c "&b;&b;&b;&b;&b;&b;&b;&b;&b;&b;"><!ENTITY d "&c;&c;&c;&c;&c;&c;&c;&c;&c;&c;">
                <!ENTITY e "&d;&d;&d;&d;&d;&d;&d;&d;&d;&d;"><!ENTITY f "&e;&e;&e;&e;&e;&e;&e;&e;&e;&e;">
                <!ENTITY g "&f;&f;&f;&f;&f;&f;&f;&f;&f;&f;"><!ENTITY h "&g;&g;&g;&g;&g;&g;&g;&g;&g;&g;">]><a>&h;</a>""");

        assertTimeoutPreemptively(Duration.ofSeconds(20),
                () -> assertEquals(4, new ConfigReader().read(directory).files().size()));
    }
}
