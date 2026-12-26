package io.github.rnachoc.migra.rewrite.recipe;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.rnachoc.migra.rewrite.AnalysisException;
import io.github.rnachoc.migra.rewrite.Sources;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Compares two small trees and takes the changes of one into the other.
 *
 * @author Ignacio Rodriguez Caro
 */
class SourceTreeTest {

    @TempDir
    private Path directory;
    private SourceTree before;
    private SourceTree after;

    /** Writes the same application twice, and changes the second one. */
    @BeforeEach
    void writeTrees() throws IOException {
        for (String tree : new String[] {"before/", "after/"}) {
            Sources.write(directory, tree + "pom.xml", "<project/>");
            Sources.write(directory, tree + "src/Same.java", "same");
            Sources.write(directory, tree + "src/Changed.java", tree);
            Sources.write(directory, tree + "target/classes/Output.txt", tree);
            Sources.write(directory, tree + ".git/HEAD", tree);
        }
        Sources.write(directory, "before/src/Old.java", "old");
        Sources.write(directory, "after/src/new/New.java", "new");
        Sources.write(directory, "after/src/target/Aim.java", "a package can have this name");
        before = new SourceTree(directory.resolve("before"));
        after = new SourceTree(directory.resolve("after"));
    }

    /** Every kind of change is found. The output of the build and the data of Git do not count. */
    @Test
    void findsChanges() {
        assertEquals(Map.of("src/Changed.java", SourceTree.Change.CHANGED, "src/Old.java", SourceTree.Change.DELETED,
                "src/new/New.java", SourceTree.Change.ADDED, "src/target/Aim.java", SourceTree.Change.ADDED),
                before.changesTo(after));
    }

    /** After taking the changes both trees have the same sources, and the output of the build stays. */
    @Test
    void takesChanges() throws IOException {
        before.take(after, before.changesTo(after));

        assertTrue(before.changesTo(after).isEmpty());
        assertArrayEquals("after/".getBytes(), Files.readAllBytes(directory.resolve("before/src/Changed.java")));
        assertEquals("before/", Files.readString(directory.resolve("before/target/classes/Output.txt")));
    }

    /** A link in the changed copy could bring in any file of this machine. */
    @Test
    void refusesLinks() throws IOException {
        Files.createSymbolicLink(directory.resolve("after/src/Link.java"), directory.resolve("before/pom.xml"));

        assertEquals("not a regular file: src/Link.java",
                assertThrows(AnalysisException.class, () -> before.changesTo(after)).getMessage());
    }
}
