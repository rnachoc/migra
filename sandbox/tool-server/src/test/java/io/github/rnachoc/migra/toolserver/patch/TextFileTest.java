package io.github.rnachoc.migra.toolserver.patch;

import static java.nio.charset.StandardCharsets.ISO_8859_1;
import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.rnachoc.migra.toolserver.Refusal;
import org.junit.jupiter.api.Test;

/**
 * A patch changes its lines and keeps every other byte of a legacy file.
 *
 * @author Ignacio Rodriguez Caro
 */
class TextFileTest {

    private final DiffParser parser = new DiffParser();

    /** Applies hunks to the bytes of a file. */
    private byte[] apply(byte[] before, String hunks) {
        FilePatch patch = parser.parse("--- a/x\n+++ b/x\n" + hunks).getFirst();
        return TextFile.decode("x", before).apply(patch).encode();
    }

    /** Applies hunks to a text in UTF-8. */
    private String apply(String before, String hunks) {
        return new String(apply(before.getBytes(UTF_8), hunks), UTF_8);
    }

    /** Two hunks, and the lines between them stay. */
    @Test
    void changesOnlyTheLinesOfThePatch() {
        assertEquals("a\nB\nc\nd\ne\nF\n", apply("a\nb\nc\nd\ne\nf\n",
                "@@ -1,3 +1,3 @@\n a\n-b\n+B\n c\n@@ -5,2 +5,2 @@\n e\n-f\n+F\n"));
    }

    /** The two places where a hunk has no line on one side. */
    @Test
    void insertsAtTheStartAndAtTheEnd() {
        assertEquals("0\na\n", apply("a\n", "@@ -0,0 +1 @@\n+0\n"));
        assertEquals("a\nb\n", apply("a\n", "@@ -1 +1,2 @@\n a\n+b\n"));
    }

    /** New lines get the line ending that the file has. */
    @Test
    void keepsWindowsLineEndings() {
        assertEquals("a\r\nB\r\nB2\r\nc\r\n", apply("a\r\nb\r\nc\r\n", "@@ -2 +2,2 @@\n-b\n+B\n+B2\n"));
    }

    /** The last line of a file may have no line ending, and a patch can take it away. */
    @Test
    void keepsAMissingNewlineAndAddsOneWhereItIsNeeded() {
        assertEquals("A\nb", apply("a\nb", "@@ -1 +1 @@\n-a\n+A\n"));
        assertEquals("a\nb\n", apply("a", "@@ -1 +1,2 @@\n a\n+b\n"));
        assertEquals("b", apply("a\n", "@@ -1 +1 @@\n-a\n+b\n\\ No newline at end of file\n"));
    }

    /** A file in ISO-8859-1 stays in ISO-8859-1. */
    @Test
    void keepsTheEncodingOfALegacyFile() {
        byte[] before = "// pi\u00f1a\nint a;\n".getBytes(ISO_8859_1);
        assertArrayEquals("// pi\u00f1a\nint \u00e1;\n".getBytes(ISO_8859_1), apply(before, "@@ -2 +2 @@\n-int a;\n+int \u00e1;\n"));
    }

    /** It would become a question mark in the file. */
    @Test
    void refusesACharacterThatTheEncodingDoesNotHave() {
        byte[] before = "// pi\u00f1a\nint a;\n".getBytes(ISO_8859_1);
        assertThrows(Refusal.class, () -> apply(before, "@@ -2 +2 @@\n-int a;\n+int \u4e2d;\n"));
    }

    /** A byte zero means that this is not text. */
    @Test
    void refusesABinaryFile() {
        assertThrows(Refusal.class, () -> TextFile.decode("x", new byte[] {1, 0, 2}));
    }

    /** Lines are never applied in another place, but the hint says where they are. */
    @Test
    void refusesAPatchForAnotherVersionAndSaysWhereTheLinesAre() {
        Refusal refusal = assertThrows(Refusal.class, () -> apply("0\n0\na\nb\n", "@@ -1,2 +1,2 @@\n a\n-b\n+B\n"));
        assertTrue(refusal.reason().contains("line 1"), refusal::reason);
        assertTrue(refusal.hint().contains("line 3"), refusal::hint);

        assertThrows(Refusal.class, () -> apply("a\n", "@@ -5 +5 @@\n-a\n+A\n"));
        // The second hunk starts before the end of the first.
        assertThrows(Refusal.class, () -> apply("a\nb\nc\n", "@@ -2 +2 @@\n-b\n+B\n@@ -1 +1 @@\n-a\n+A\n"));
    }
}
