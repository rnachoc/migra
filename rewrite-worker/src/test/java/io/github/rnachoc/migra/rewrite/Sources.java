package io.github.rnachoc.migra.rewrite;

import java.io.IOException;
import java.io.StringWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import java.util.stream.Stream;
import javax.tools.JavaCompiler;
import javax.tools.StandardJavaFileManager;
import javax.tools.ToolProvider;

/**
 * Compiles small classes for Java 8, so that the tests look at real class files.
 *
 * @author Ignacio Rodriguez Caro
 */
public final class Sources {

    /** Not meant to be created. */
    private Sources() {
    }

    /** Writes a source file below a directory and returns its path. The name is {@code package/Class.java}. */
    public static Path write(Path directory, String name, String source) throws IOException {
        Path file = directory.resolve(name);
        Files.createDirectories(file.getParent());
        return Files.writeString(file, source);
    }

    /** Compiles every source file below a directory for Java 8, with line numbers. */
    public static void compile(Path sources, Path classes, Path... classpath) throws IOException {
        Files.createDirectories(classes);
        List<Path> files;
        try (Stream<Path> found = Files.walk(sources)) {
            files = found.filter(file -> file.toString().endsWith(".java")).toList();
        }
        List<String> options = new ArrayList<>(List.of("--release", "8", "-g", "-proc:none", "-nowarn", "-d",
                classes.toString(), "-cp", String.join(System.getProperty("path.separator"),
                        Stream.of(classpath).map(Path::toString).toList())));
        JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        StringWriter messages = new StringWriter();
        try (StandardJavaFileManager manager = compiler.getStandardFileManager(null, null, null)) {
            boolean compiled = compiler.getTask(messages, manager, null, options, null,
                    manager.getJavaFileObjectsFromPaths(files)).call();
            if (!compiled) {
                throw new IllegalStateException(messages.toString());
            }
        }
    }

    /** Compiles one class and returns the directory with its class file. */
    public static Path compileOne(Path directory, String name, String source, Path... classpath) throws IOException {
        Path sources = directory.resolve("src");
        write(sources, name, source);
        Path classes = directory.resolve("classes");
        compile(sources, classes, classpath);
        return classes;
    }

    /** Packs a directory of classes into a jar file. */
    public static void jar(Path classes, Path file) throws IOException {
        Files.createDirectories(file.getParent());
        try (JarOutputStream jar = new JarOutputStream(Files.newOutputStream(file));
             Stream<Path> found = Files.walk(classes)) {
            for (Path entry : found.filter(Files::isRegularFile).sorted().toList()) {
                jar.putNextEntry(new JarEntry(classes.relativize(entry).toString().replace('\\', '/')));
                jar.write(Files.readAllBytes(entry));
                jar.closeEntry();
            }
        }
    }
}
