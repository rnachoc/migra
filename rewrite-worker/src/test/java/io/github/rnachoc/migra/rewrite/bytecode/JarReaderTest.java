package io.github.rnachoc.migra.rewrite.bytecode;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.rnachoc.migra.rewrite.Sources;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Checks what the reader takes out of the jar file of a library.
 *
 * @author Ignacio Rodriguez Caro
 */
class JarReaderTest {

    @TempDir
    private Path directory;

    /** It lists the classes and what they use, counts what it cannot read and leaves out newer versions. */
    @Test
    void readsClassesAndCountsBrokenOnes() throws IOException {
        Path classes = Sources.compileOne(directory, "a/A.java", "package a; class A { java.util.Currency field; }");
        Files.writeString(classes.resolve("a/Broken.class"), "text");
        Files.createDirectories(classes.resolve("META-INF/versions/9/a"));
        Files.writeString(classes.resolve("META-INF/versions/9/a/New.class"), "text");
        Path jar = directory.resolve("a.jar");
        Sources.jar(classes, jar);

        JarReader.JarFacts facts = new JarReader().read(jar);

        assertEquals(Set.of("a.A", "a.Broken"), facts.classes());
        assertTrue(facts.types().contains("java.util.Currency"));
        assertEquals(1, facts.unreadable());
    }

    /** The caller decides what to do with a file that is not a jar. */
    @Test
    void failsOnAFileThatIsNotAJar() throws IOException {
        Path file = Files.writeString(directory.resolve("a.jar"), "text");

        assertThrows(IOException.class, () -> new JarReader().read(file));
    }
}
