package io.github.rnachoc.migra.toolserver.patch;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.rnachoc.migra.toolserver.Refusal;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * The parser takes plain unified diffs and refuses everything that could be read in two ways.
 *
 * @author Ignacio Rodriguez Caro
 */
class DiffParserTest {

    private static final String CHANGE = """
            diff --git a/app/Order.java b/app/Order.java
            index 1111111..2222222 100644
            --- a/app/Order.java
            +++ b/app/Order.java
            @@ -1,3 +1,4 @@ class Order
             one
            -two
            +TWO
            +and a half
             three
            """;

    private final DiffParser parser = new DiffParser();

    /** Reads the path, the action, the counts and the hunks of a changed file. */
    @Test
    void readsAChange() {
        FilePatch patch = parser.parse(CHANGE).getFirst();

        assertEquals("app/Order.java", patch.path());
        assertEquals(FilePatch.Action.CHANGE, patch.action());
        assertEquals(2, patch.added());
        assertEquals(1, patch.removed());
        assertEquals(1, patch.hunks().getFirst().oldStart());
        assertEquals(5, patch.hunks().getFirst().lines().size());
    }

    /** Reads files that appear and go, with and without the headers of git. */
    @Test
    void readsANewFileADeletedFileAndPathsWithoutPrefix() {
        List<FilePatch> patches = parser.parse("""
                diff --git a/new.txt b/new.txt
                new file mode 100644
                --- /dev/null
                +++ b/new.txt
                @@ -0,0 +1 @@
                +hello
                \\ No newline at end of file
                --- old.txt\t2026-01-01 10:00:00
                +++ /dev/null
                @@ -1 +0,0 @@
                -bye
                """);

        assertEquals(List.of("new.txt", "old.txt"), patches.stream().map(FilePatch::path).toList());
        assertEquals(List.of(FilePatch.Action.CREATE, FilePatch.Action.DELETE), patches.stream().map(FilePatch::action).toList());
        assertTrue(patches.getFirst().hunks().getFirst().lines().getFirst().endsWithoutNewline());
    }

    /** Inside a hunk the line counts decide, so `+++ b/pom.xml` is text there. */
    @Test
    void aLineThatLooksLikeAHeaderIsContentInsideAHunk() {
        FilePatch patch = parser.parse("""
                --- a/query.sql
                +++ b/query.sql
                @@ -1,2 +1,2 @@
                --- a comment
                +++ b/pom.xml
                 select 1
                """).getFirst();

        assertEquals("query.sql", patch.path());
        assertEquals("-- a comment", patch.hunks().getFirst().lines().get(0).text());
        assertEquals("++ b/pom.xml", patch.hunks().getFirst().lines().get(1).text());
    }

    /** Models and editors drop the space of an empty context line. */
    @Test
    void anEmptyLineIsAnEmptyContextLine() {
        FilePatch patch = parser.parse("--- a/x\n+++ b/x\n@@ -1,3 +1,3 @@\n one\n\n-three\n+THREE\n").getFirst();
        assertEquals(DiffLine.Kind.CONTEXT, patch.hunks().getFirst().lines().get(1).kind());
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "",
        "just text\n",
        "--- a/x\n",
        "--- a/x\n+++ b/x\n",
        "--- a/x\n+++ b/x\n@@ -1 +1 @@\n",
        "--- a/x\n+++ b/x\n@@ -1,2 +1,2 @@\n-one\n+ONE\n",
        "--- a/x\n+++ b/x\n@@ -1 +1 @@\n-one\n+ONE\n+more\n",
        "--- a/x\n+++ b/x\n@@ -1 +1 @@\n one\n",
        "--- a/x\n+++ b/x\n@@ -9999999999 +1 @@\n-one\n+ONE\n",
        "--- a/x\n+++ b/y\n@@ -1 +1 @@\n-one\n+ONE\n",
        "--- /dev/null\n+++ /dev/null\n@@ -1 +1 @@\n-one\n+ONE\n",
        "--- /dev/null\n+++ b/x\n@@ -1 +1 @@\n-one\n+ONE\n",
        "diff --git a/x b/y\nsimilarity index 100%\nrename from x\nrename to y\n",
        "diff --git a/x b/x\nold mode 100644\nnew mode 100755\n",
        "diff --git a/x b/x\nnew file mode 120000\n--- /dev/null\n+++ b/x\n@@ -0,0 +1 @@\n+/etc/passwd\n",
        "diff --git a/x b/x\nBinary files a/x and b/x differ\n",
        "diff --git a/x b/x\nGIT binary patch\nliteral 1\n",
        // The two headers name different files: the reader of one would see another change than the reader of the other.
        "diff --git a/x b/x\n--- a/pom.xml\n+++ b/pom.xml\n@@ -1 +1 @@\n-one\n+ONE\n",
        "--- a/x\n+++ b/x\n@@ -1 +1 @@\n-one\n+ONE\n--- a/x\n+++ b/x\n@@ -1 +1 @@\n-one\n+ONE\n",
    })
    /** Broken diffs, renames, modes, links, binary files and headers that contradict each other. */
    void refusesWhatIsNotAPlainUnifiedDiff(String diff) {
        assertThrows(Refusal.class, () -> parser.parse(diff));
    }

    /** Too many lines, too many files or too many characters. */
    @Test
    void refusesPatchesOverTheLimits() {
        String large = "--- /dev/null\n+++ b/x\n@@ -0,0 +1,401 @@\n" + "+line\n".repeat(401);
        assertTrue(assertThrows(Refusal.class, () -> parser.parse(large)).reason().contains("401"));

        StringBuilder many = new StringBuilder();
        for (int i = 0; i < 11; i++) {
            many.append("--- /dev/null\n+++ b/f").append(i).append("\n@@ -0,0 +1 @@\n+x\n");
        }
        assertTrue(assertThrows(Refusal.class, () -> parser.parse(many.toString())).reason().contains("11"));

        String wide = "--- /dev/null\n+++ b/x\n@@ -0,0 +1 @@\n+" + "x".repeat(DiffParser.MAX_CHARACTERS) + "\n";
        assertThrows(Refusal.class, () -> parser.parse(wide));
    }
}
