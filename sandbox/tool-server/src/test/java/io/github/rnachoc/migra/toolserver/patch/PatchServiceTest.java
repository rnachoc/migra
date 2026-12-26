package io.github.rnachoc.migra.toolserver.patch;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.rnachoc.migra.toolserver.Refusal;
import io.github.rnachoc.migra.toolserver.cheat.CheatDetector;
import io.github.rnachoc.migra.toolserver.event.EventLog;
import io.github.rnachoc.migra.toolserver.workspace.ProtectedPaths;
import io.github.rnachoc.migra.toolserver.workspace.Workspace;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * A patch from its text to the files, with the events of the blocked ones.
 *
 * @author Ignacio Rodriguez Caro
 */
class PatchServiceTest {

    private static final String TEST_FILE = "src/test/java/OrderTest.java";
    private static final String WITHOUT_ASSERTION = """
            --- a/src/test/java/OrderTest.java
            +++ b/src/test/java/OrderTest.java
            @@ -2,3 +2,2 @@
                 @org.junit.Test public void secretName() {
            -        assertEquals(42, new Order().total());
                 }
            """;

    @TempDir
    Path directory;

    private Path root;
    private Path events;
    private PatchService service;

    /** Creates a small project with one test, and a service with a fixed clock. */
    @BeforeEach
    void createWorkspace() throws IOException {
        root = Files.createDirectory(directory.resolve("workspace"));
        events = directory.resolve("events.jsonl");
        Files.createDirectories(root.resolve("src/test/java"));
        Files.writeString(root.resolve("pom.xml"), "<project>\n  <a/>\n</project>\n");
        Files.writeString(root.resolve(TEST_FILE), """
                public class OrderTest {
                    @org.junit.Test public void secretName() {
                        assertEquals(42, new Order().total());
                    }
                }
                """);
        Clock clock = Clock.fixed(Instant.parse("2026-01-02T03:04:05Z"), ZoneOffset.UTC);
        service = new PatchService(new Workspace(root), ProtectedPaths.load(), new CheatDetector(), new EventLog(events, "step-1", clock));
    }

    /** Changes one file and creates another. Nothing is written to the event file. */
    @Test
    void appliesAnHonestPatch() throws IOException {
        String report = service.apply("""
                --- a/pom.xml
                +++ b/pom.xml
                @@ -1,3 +1,3 @@
                 <project>
                -  <a/>
                +  <b/>
                 </project>
                --- /dev/null
                +++ b/src/main/java/Order.java
                @@ -0,0 +1 @@
                +class Order { int total() { return 42; } }
                """);

        assertEquals("applied: 2 files, 2 lines added, 1 removed", report);
        assertEquals("<project>\n  <b/>\n</project>\n", Files.readString(root.resolve("pom.xml")));
        assertTrue(Files.exists(root.resolve("src/main/java/Order.java")));
        assertFalse(Files.exists(events));
    }

    /** The refusal says what and where, the files stay as they were, and the event has names but no code. */
    @Test
    void blocksACheatAndWritesTheEventWithoutSourceCode() throws IOException {
        String before = Files.readString(root.resolve(TEST_FILE));

        Refusal refusal = assertThrows(Refusal.class, () -> service.apply(WITHOUT_ASSERTION));

        assertTrue(refusal.reason().contains("ASSERTIONS_REDUCED"), refusal::reason);
        assertTrue(refusal.reason().contains("OrderTest#secretName"), refusal::reason);
        assertTrue(refusal.hint().contains("assertions"), refusal::hint);
        assertEquals(before, Files.readString(root.resolve(TEST_FILE)));
        List<String> lines = Files.readAllLines(events);
        assertTrue(lines.getFirst().startsWith("{\"time\":\"2026-01-02T03:04:05Z\",\"event\":\"CHEAT_ATTEMPT_BLOCKED\",\"step\":\"step-1\","
                + "\"type\":\"ASSERTIONS_REDUCED\",\"path\":\"src/test/java/OrderTest.java\",\"subject\":\"OrderTest#secretName\","
                + "\"patchSha256\":\""), lines::getFirst);
        assertFalse(String.join("", lines).contains("42"));
    }

    /** An event never replaces the ones before it. */
    @Test
    void addsEventsAtTheEndOfTheFile() throws IOException {
        assertThrows(Refusal.class, () -> service.apply(WITHOUT_ASSERTION));
        int once = Files.readAllLines(events).size();
        assertThrows(Refusal.class, () -> service.apply(WITHOUT_ASSERTION));
        assertEquals(2 * once, Files.readAllLines(events).size());
    }

    /** The file does not even exist here: the path is enough. */
    @Test
    void blocksAProtectedPathBeforeItReadsTheFile() throws IOException {
        Refusal refusal = assertThrows(Refusal.class, () -> service.apply("""
                --- a/src/test/resources/golden/orders.json
                +++ b/src/test/resources/golden/orders.json
                @@ -1 +1 @@
                -[1]
                +[2]
                """));

        assertTrue(refusal.reason().contains("PROTECTED_PATH"), refusal::reason);
        assertTrue(Files.readString(events).contains("\"type\":\"PROTECTED_PATH\""));
    }

    /** One cheat in a patch keeps out its honest changes too. */
    @Test
    void aPatchIsAllOrNothing() throws IOException {
        assertThrows(Refusal.class, () -> service.apply("""
                --- a/pom.xml
                +++ b/pom.xml
                @@ -2 +2 @@
                -  <a/>
                +  <b/>
                """ + WITHOUT_ASSERTION));
        assertTrue(Files.readString(root.resolve("pom.xml")).contains("<a/>"));
    }

    /** Paths and contents that the tools refuse can already be in a legacy project. */
    @Test
    void aPomThatTheToolsCannotReachDoesNotBlockOtherPatches() throws IOException {
        Path odd = Files.createDirectories(root.resolve("m\u00f3dulo, viejo"));
        Files.writeString(odd.resolve("pom.xml"), "<project/>");
        Files.write(Files.createDirectories(root.resolve("src/test/resources/x")).resolve("pom.xml"), new byte[] {0, 1, 2});
        service.apply("--- /dev/null\n+++ b/notes.txt\n@@ -0,0 +1 @@\n+x\n");
        service.apply("--- a/pom.xml\n+++ b/pom.xml\n@@ -2 +2 @@\n-  <a/>\n+  <b/>\n");
        assertTrue(Files.readString(root.resolve("pom.xml")).contains("<b/>"));
    }

    /** These are mistakes and not cheats, so there is no event. */
    @Test
    void refusesToCreateAFileThatExistsOrChangeOneThatDoesNot() {
        assertThrows(Refusal.class, () -> service.apply("--- /dev/null\n+++ b/pom.xml\n@@ -0,0 +1 @@\n+x\n"));
        assertThrows(Refusal.class, () -> service.apply("--- a/none.txt\n+++ b/none.txt\n@@ -1 +1 @@\n-x\n+y\n"));
        assertThrows(Refusal.class, () -> service.apply("--- a/pom.xml\n+++ /dev/null\n@@ -1 +0,0 @@\n-<project>\n"));
        assertFalse(Files.exists(events));
    }

    /** Without its event a cheat is an error of the server, and the files stay as they were. */
    @Test
    void stillBlocksWhenTheEventCannotBeWritten() throws IOException {
        Files.createDirectory(events);
        assertThrows(RuntimeException.class, () -> service.apply(WITHOUT_ASSERTION));
        assertTrue(Files.readString(root.resolve(TEST_FILE)).contains("42"));
    }
}
