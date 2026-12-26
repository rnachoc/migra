package io.github.rnachoc.migra.rewrite.bytecode;

import java.io.IOException;
import java.lang.classfile.ClassFile;
import java.nio.file.Path;
import java.util.Enumeration;
import java.util.SortedSet;
import java.util.TreeSet;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;

/**
 * Reads the classes of a library: which ones it has and which ones they refer to.
 *
 * @author Ignacio Rodriguez Caro
 */
public final class JarReader {

    /**
     * The classes of one library.
     *
     * @param classes    binary names of the classes in it
     * @param types      binary names of the classes they refer to
     * @param unreadable number of class files that could not be parsed
     */
    public record JarFacts(SortedSet<String> classes, SortedSet<String> types, int unreadable) {
    }

    /** Reads a jar file. Classes for newer Java versions (multi-release) are left out. */
    public JarFacts read(Path file) throws IOException {
        SortedSet<String> classes = new TreeSet<>();
        SortedSet<String> types = new TreeSet<>();
        int unreadable = 0;
        try (JarFile jar = new JarFile(file.toFile(), false)) {
            for (Enumeration<JarEntry> entries = jar.entries(); entries.hasMoreElements(); ) {
                JarEntry entry = entries.nextElement();
                String name = entry.getName();
                if (!name.endsWith(".class") || name.startsWith("META-INF/")) {
                    continue;
                }
                classes.add(name.substring(0, name.length() - ".class".length()).replace('/', '.'));
                try {
                    types.addAll(ReferencedTypes.of(ClassFile.of().parse(jar.getInputStream(entry).readAllBytes())));
                } catch (IllegalArgumentException _) {
                    unreadable++;
                }
            }
        }
        return new JarFacts(classes, types, unreadable);
    }
}
