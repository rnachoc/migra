package io.github.rnachoc.migra.toolserver.cheat;

import com.sun.source.tree.CompilationUnitTree;
import com.sun.source.util.JavacTask;
import io.github.rnachoc.migra.toolserver.Refusal;
import java.io.IOException;
import java.io.OutputStream;
import java.io.PrintWriter;
import java.io.UncheckedIOException;
import java.net.URI;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import javax.tools.Diagnostic;
import javax.tools.DiagnosticCollector;
import javax.tools.JavaCompiler;
import javax.tools.JavaFileObject;
import javax.tools.SimpleJavaFileObject;
import javax.tools.ToolProvider;

/**
 * Reads Java files with the parser of javac, so that comments, unicode escapes and odd formatting cannot hide
 * anything. It only parses: nothing of the project is compiled, loaded or run.
 *
 * @author Ignacio Rodriguez Caro
 */
final class JavaSourceReader {

    private static final List<List<String>> LANGUAGE_LEVELS =
            List.of(List.of("-proc:none"), List.of("-proc:none", "--source", "8", "-Xlint:-options"));

    private final JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
    private final StepLimit limit;

    /** @param limit shared by all files of a patch */
    JavaSourceReader(StepLimit limit) {
        this.limit = limit;
    }

    /**
     * Reads one file, with the current Java first and then with Java 8, where `_` and `enum` names differ. No source
     * gives no facts.
     */
    SourceFacts read(String path, String source) {
        if (source == null) {
            return SourceFacts.NONE;
        }
        DiagnosticCollector<JavaFileObject> problems = new DiagnosticCollector<>();
        for (List<String> options : LANGUAGE_LEVELS) {
            problems = new DiagnosticCollector<>();
            CompilationUnitTree unit = parse(source, options, problems);
            if (firstError(problems).isEmpty()) {
                return new UnitReader(unit, JavaRules.isTestSource(path), limit).read();
            }
        }
        Diagnostic<?> error = firstError(problems).orElseThrow();
        throw new Refusal(
                "%s does not parse at line %d: %s".formatted(path, error.getLineNumber(), error.getMessage(Locale.ENGLISH)),
                "Send a patch after which every Java file is complete and well formed.");
    }

    /** Parses a text in memory. Problems go to the collector. */
    private CompilationUnitTree parse(String source, List<String> options, DiagnosticCollector<JavaFileObject> problems) {
        JavaFileObject file = new SimpleJavaFileObject(URI.create("string:///Source.java"), JavaFileObject.Kind.SOURCE) {
            /** Returns the text, instead of reading a file. */
            @Override
            public CharSequence getCharContent(boolean ignoreEncodingErrors) {
                return source;
            }
        };
        PrintWriter nowhere = new PrintWriter(OutputStream.nullOutputStream());
        JavacTask task = (JavacTask) compiler.getTask(nowhere, null, problems, options, null, List.of(file));
        try {
            return task.parse().iterator().next();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } catch (IllegalStateException e) {
            // javac wraps its own failures in this one, a stack overflow above all.
            throw new Refusal("a Java file cannot be parsed, probably because it is nested too deeply",
                    "Split the long expression or the nested blocks.");
        }
    }

    /** Returns the first error, without warnings. */
    private static Optional<Diagnostic<? extends JavaFileObject>> firstError(DiagnosticCollector<JavaFileObject> problems) {
        return problems.getDiagnostics().stream()
                .filter(problem -> problem.getKind() == Diagnostic.Kind.ERROR)
                .findFirst();
    }
}
