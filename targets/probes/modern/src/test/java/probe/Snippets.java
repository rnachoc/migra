package probe;

import java.io.IOException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.UnaryOperator;
import javax.tools.Diagnostic;
import javax.tools.DiagnosticCollector;
import javax.tools.JavaCompiler;
import javax.tools.JavaFileObject;
import javax.tools.StandardJavaFileManager;
import javax.tools.ToolProvider;

/**
 * Compiles legacy snippet files from shared-src, optionally rewritten, on the current JDK and classpath.
 *
 * @author Ignacio Rodriguez Caro
 */
final class Snippets {

    /** What the Jakarta recipes do to imports: javax.persistence becomes jakarta.persistence. */
    static final UnaryOperator<String> JAKARTA = s -> s.replace("javax.persistence.", "jakarta.persistence.");

    /** What the commons-lang 2 to 3 recipe does: package rename only. */
    static final UnaryOperator<String> LANG3 = s -> s.replace("org.apache.commons.lang.", "org.apache.commons.lang3.");

    /** Naive rewrite, not a recipe: drop the removed @Type(type = "yes_no") mapping and keep a plain boolean. */
    static final UnaryOperator<String> DROP_YES_NO = s -> s
            .replace("    @Type(type = \"yes_no\")\n", "")
            .replace("import org.hibernate.annotations.Type;\n", "");

    /**
     * What the compiler said, and a class loader with the classes.
     *
     * @param errors messages of the errors, empty if the code compiles
     * @param loader finds the compiled classes
     */
    record Result(List<String> errors, ClassLoader loader) {
        /** Tells whether the code compiled. */
        boolean ok() {
            return errors.isEmpty();
        }

        /** Returns a compiled class of the snippets. */
        Class<?> load(String simpleName) throws ClassNotFoundException {
            return Class.forName("snippets." + simpleName, true, loader);
        }

        /** The errors, one per line, for the message of a failed test. */
        @Override
        public String toString() {
            return String.join("\n", errors);
        }
    }

    /** There are no instances: every method is static. */
    private Snippets() {
    }

    /** Rewrites the source of each snippet and compiles them together, in a new temporary directory. */
    static Result compile(UnaryOperator<String> rewrite, String... names) throws IOException {
        Path src = Path.of(System.getProperty("shared.src"), "snippets");
        Path work = Files.createTempDirectory("snippets");
        Path srcOut = Files.createDirectories(work.resolve("src/snippets"));
        Path classes = Files.createDirectories(work.resolve("classes"));
        List<Path> files = new ArrayList<>();
        for (String name : names) {
            String text = Files.readString(src.resolve(name + ".java"), StandardCharsets.UTF_8);
            Path file = srcOut.resolve(name + ".java");
            Files.writeString(file, rewrite.apply(text), StandardCharsets.UTF_8);
            files.add(file);
        }
        JavaCompiler javac = ToolProvider.getSystemJavaCompiler();
        DiagnosticCollector<JavaFileObject> diagnostics = new DiagnosticCollector<>();
        try (StandardJavaFileManager fm = javac.getStandardFileManager(diagnostics, null, StandardCharsets.UTF_8)) {
            List<String> options = List.of("-proc:none", "-classpath", System.getProperty("java.class.path"),
                    "-d", classes.toString());
            javac.getTask(null, fm, diagnostics, options, null, fm.getJavaFileObjectsFromPaths(files)).call();
        }
        List<String> errors = new ArrayList<>();
        for (Diagnostic<? extends JavaFileObject> d : diagnostics.getDiagnostics()) {
            if (d.getKind() == Diagnostic.Kind.ERROR) {
                errors.add(d.getMessage(null));
            }
        }
        ClassLoader loader = new URLClassLoader(new URL[] {classes.toUri().toURL()}, Snippets.class.getClassLoader());
        return new Result(errors, loader);
    }

    /** Compiles the snippets as they are. */
    static Result compile(String... names) throws IOException {
        return compile(UnaryOperator.identity(), names);
    }
}
