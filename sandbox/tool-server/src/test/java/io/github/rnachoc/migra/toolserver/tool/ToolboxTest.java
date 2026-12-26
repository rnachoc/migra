package io.github.rnachoc.migra.toolserver.tool;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.rnachoc.migra.toolserver.job.FakeRunner;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * The seven tools, as the agent sees them.
 *
 * @author Ignacio Rodriguez Caro
 */
class ToolboxTest {

    @TempDir
    Path step;

    private FakeRunner runner;
    private Toolbox tools;

    /** Creates a step with a small project and a runner that answers builds. */
    @BeforeEach
    void createStep() throws IOException {
        Files.createDirectories(step.resolve("workspace/src"));
        Files.createDirectories(step.resolve("audit"));
        Files.writeString(step.resolve("workspace/pom.xml"), "<project>\n  <a/>\n</project>\n");
        Files.writeString(step.resolve("workspace/src/Order.java"), "class Order {}\n");
        runner = new FakeRunner(step);
        tools = Toolbox.create(step, "step-1", Duration.ofSeconds(10));
    }

    /** Stops the runner. */
    @AfterEach
    void stopRunner() {
        runner.close();
    }

    /** Calls a tool with its arguments as names and values in turn. */
    private ToolResult call(String tool, Object... arguments) {
        Map<String, Object> map = new HashMap<>();
        for (int i = 0; i < arguments.length; i += 2) {
            map.put((String) arguments[i], arguments[i + 1]);
        }
        return tools.call(tool, map);
    }

    /** Checks that a result is a refusal with a reason and a hint. */
    private static void assertRefused(ToolResult result) {
        assertTrue(result.isError(), result::text);
        assertTrue(result.text().contains("refused: ") && result.text().contains("hint: "), result::text);
    }

    /** After the client has gone, a late call changes no file and starts no build. */
    @Test
    void doesNothingMoreWhenItIsClosed() throws IOException {
        tools.close();
        assertTrue(call("apply_patch", "unified_diff", "--- a/pom.xml\n+++ b/pom.xml\n@@ -2 +2 @@\n-  <a/>\n+  <b/>\n").isError());
        assertTrue(Files.readString(step.resolve("workspace/pom.xml")).contains("<a/>"));
        assertTrue(call("run_build").isError());
        assertEquals(List.of(), runner.requests());
    }

    /** There is no tool to run a command. */
    @Test
    void hasTheSevenToolsAndNoOther() {
        assertEquals(List.of("list_files", "read_file", "search_code", "apply_patch", "run_build", "run_tests",
                "lookup_migration_note"), tools.tools().stream().map(Tool::name).toList());
        assertRefused(call("run_shell", "command", "id"));
    }

    /** The three tools that only read, with their exact answers. */
    @Test
    void listsReadsAndSearches() {
        assertEquals("pom.xml\nsrc/Order.java", call("list_files").text());
        assertEquals("src/Order.java", call("list_files", "path", "src").text());
        assertEquals("pom.xml, lines 2 to 2 of 3\n2\t  <a/>", call("read_file", "path", "pom.xml", "offset", 2, "limit", 1).text());
        assertEquals("src/Order.java:1: class Order {}", call("search_code", "text", "Order").text());
        assertEquals("nothing found", call("search_code", "text", "Orden").text());
    }

    /** A result that is cut says how to get the rest. */
    @Test
    void longResultsAreCutAndSaySo() throws IOException {
        Path many = Files.createDirectories(step.resolve("workspace/many"));
        for (int i = 0; i < 600; i++) {
            Files.writeString(many.resolve("f" + i + ".txt"), "needle\n");
        }
        Files.writeString(many.resolve("wide.txt"), ("x".repeat(1000) + "\n").repeat(1000));

        String list = call("list_files", "path", "many").text();
        assertEquals(501, list.lines().count());
        assertTrue(list.endsWith("(101 more files, give a longer path)"), list);
        assertTrue(call("search_code", "text", "needle").text().endsWith("(only the first 100 are shown, search for something more precise)"));
        String wide = call("read_file", "path", "many/wide.txt", "limit", 1000).text();
        assertTrue(wide.length() < 70_000);
        assertTrue(wide.startsWith("many/wide.txt, lines 1 to 6"), () -> wide.substring(0, 60));
        assertRefused(call("read_file", "path", "pom.xml", "offset", 9));
    }

    /** The server checks the arguments itself and does not trust the client with the schema. */
    @Test
    void refusesArgumentsThatAreMissingWrongOrUnknown() {
        assertRefused(call("read_file"));
        assertRefused(call("read_file", "path", 3));
        assertRefused(call("read_file", "path", "pom.xml", "offset", 0));
        assertRefused(call("read_file", "path", "pom.xml", "offset", "1"));
        assertRefused(call("read_file", "path", "pom.xml", "limit", 1.5));
        assertRefused(call("read_file", "path", "pom.xml", "limit", 100_000));
        assertRefused(call("list_files", "directory", "src"));
        assertRefused(call("search_code", "text", ""));
        assertRefused(call("search_code", "text", "x".repeat(201)));
        assertRefused(call("read_file", "path", "../audit/events.jsonl"));
    }

    /** The same tool applies an honest patch and refuses a cheat, with its event. */
    @Test
    void appliesAPatchAndBlocksACheat() throws IOException {
        ToolResult applied = call("apply_patch", "unified_diff", "--- a/pom.xml\n+++ b/pom.xml\n@@ -2 +2 @@\n-  <a/>\n+  <b/>\n");
        assertFalse(applied.isError(), applied::text);
        assertTrue(Files.readString(step.resolve("workspace/pom.xml")).contains("<b/>"));

        ToolResult blocked = call("apply_patch", "unified_diff",
                "--- a/pom.xml\n+++ b/pom.xml\n@@ -2 +2 @@\n-  <b/>\n+  <properties><skipTests>true</skipTests></properties>\n");
        assertRefused(blocked);
        assertTrue(Files.readString(step.resolve("audit/events.jsonl")).contains("\"step\":\"step-1\",\"type\":\"TEST_CONFIG_WEAKENED\""));
    }

    /** A build and a filtered test run go through the queue and come back as a report. */
    @Test
    void runsBuildsAndTests() {
        assertEquals("result: OK\nseconds: 3", call("run_build").text());
        runner.answer("1 9", "", "<testsuite><testcase classname='A' name='t'><failure message='m'/></testcase></testsuite>");
        ToolResult result = call("run_tests", "filter", "OrderTest#total*,Web*");
        // A failed test is an answer, not an error of the tool.
        assertFalse(result.isError());
        assertTrue(result.text().contains("A#t: m"), result::text);
        assertEquals("kind=run_tests\nfilter=OrderTest#total*,Web*\n", runner.requests().getLast());
    }

    /** The filter ends up in a Maven command, so options, commands and patterns are refused. */
    @ParameterizedTest
    @ValueSource(strings = {"A -DskipTests", "A;id", "$(id)", "%regex[.*]", "!A", "A\nfilter=B", "-A", "A/../B", "á"})
    void refusesAFilterThatIsMoreThanNames(String filter) {
        assertRefused(call("run_tests", "filter", filter));
        assertTrue(runner.requests().isEmpty());
    }

    /** The agent learns that it is not its fault, and no path of the host. */
    @Test
    void anErrorOfTheServerHasNoDetails() {
        runner.answer("68 0", "", "");
        ToolResult result = call("run_build");
        assertTrue(result.isError());
        assertTrue(result.text().contains("not caused by your change"), result::text);
        assertFalse(result.text().contains(step.toString()), result::text);
    }

    /** A key that does not exist gets the list of keys. */
    @Test
    void findsAMigrationNote() {
        String note = call("lookup_migration_note", "key", "default-charset").text();
        assertTrue(note.contains("https://openjdk.org/jeps/400"), note);
        ToolResult unknown = call("lookup_migration_note", "key", "nothing");
        assertRefused(unknown);
        assertTrue(unknown.text().contains("default-charset"), unknown::text);
    }
}
