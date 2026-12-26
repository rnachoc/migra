package io.github.rnachoc.migra.rewrite.jdk;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.rnachoc.migra.rewrite.AnalysisException;
import io.github.rnachoc.migra.rewrite.Sources;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * Runs the tools of the JDK over real classes and checks how their output is read.
 *
 * @author Ignacio Rodriguez Caro
 */
class JdkToolsTest {

    @TempDir
    private Path directory;

    /** {@code jdeps} finds a class that no JDK has any more. The compiler only sees it here because of a stand-in. */
    @Test
    void findsAnInternalApi() throws IOException {
        Path standIn = Sources.compileOne(directory.resolve("jdk"), "sun/misc/BASE64Encoder.java",
                "package sun.misc; public class BASE64Encoder { }");
        Path classes = Sources.compileOne(directory.resolve("app"), "a/A.java",
                "package a; class A { Object encoder = new sun.misc.BASE64Encoder(); }", standIn);

        assertEquals(List.of(new JdkTools.ApiUse("a.A", "sun.misc.BASE64Encoder")),
                new JdkTools().internalApis(classes));
    }

    /** {@code jdeprscan} finds what the last target release wants to remove. */
    @Test
    void findsAnApiMarkedForRemoval() throws IOException {
        Path classes = Sources.compileOne(directory, "a/A.java",
                "package a; class A { Object manager = System.getSecurityManager(); }");

        assertEquals(List.of(new JdkTools.ApiUse("a.A", "java.lang.System.getSecurityManager")),
                new JdkTools().deprecatedForRemoval(classes, List.of(directory)).uses());
    }

    /** A clean class gives nothing in either tool. */
    @Test
    void aCleanClassHasNoFindings() throws IOException {
        Path classes = Sources.compileOne(directory, "a/A.java", "package a; class A { }");

        assertEquals(List.of(), new JdkTools().internalApis(classes));
        assertEquals(new JdkTools.Deprecations(List.of(), List.of()),
                new JdkTools().deprecatedForRemoval(classes, List.of()));
    }

    /** A module that still exports the class on purpose does not count. */
    @Test
    void leavesOutWhatIsStillExported() {
        String output = """
                classes -> jdk.unsupported
                   a.A        -> sun.misc.Unsafe           JDK internal API (jdk.unsupported)
                   a.A        -> sun.security.x509.X500Name JDK internal API (java.base)
                """;

        assertEquals(List.of(new JdkTools.ApiUse("a.A", "sun.security.x509.X500Name")),
                JdkTools.parseInternalApis(output));
    }

    /** Every form of line that {@code jdeprscan} writes is understood. */
    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            class a/A uses deprecated method java/lang/Runtime::runFinalization()V (forRemoval=true) | java.lang.Runtime.runFinalization
            class a/A uses deprecated class java/lang/SecurityManager (forRemoval=true)              | java.lang.SecurityManager
            class a/A extends deprecated class java/applet/Applet (forRemoval=true)                  | java.applet.Applet
            class a/A overrides deprecated method java/lang/Object::finalize()V (forRemoval=true)    | java.lang.Object.finalize
            class a/A has field named f of deprecated type java/lang/Compiler (forRemoval=true)      | java.lang.Compiler
            class a/A has method named m having deprecated parameter type java/lang/Compiler (forRemoval=true) | java.lang.Compiler
            interface a/A has method named m having deprecated return type java/lang/Compiler (forRemoval=true) | java.lang.Compiler
            """)
    void readsEveryFormOfLine(String line, String api) {
        assertEquals(List.of(new JdkTools.ApiUse("a.A", api)),
                JdkTools.parseDeprecated("Directory classes:\n" + line + "\n").uses());
    }

    /** What the reader does not understand is an error and not a finding less. */
    @Test
    void refusesAnUnknownLine() {
        AnalysisException error = assertThrows(AnalysisException.class,
                () -> JdkTools.parseDeprecated("Directory classes:\nclass a/A does something new\n"));
        assertTrue(error.getMessage().contains("something new"));
        assertThrows(AnalysisException.class, () -> JdkTools.parseDeprecated(
                "Directory classes:\nException in thread \"main\" java.lang.OutOfMemoryError: Java heap space\n"));
        assertThrows(AnalysisException.class, () -> JdkTools.parseDeprecated(
                "Directory classes:\nerror: unexpected exception java.io.IOException\n"));
    }

    /** A library that is not there does not stop the tool, and the report names what it could not check. */
    @Test
    void namesTheClassesItDidNotFind() throws IOException {
        Path library = Sources.compileOne(directory.resolve("library"), "b/B.java",
                "package b; public class B { public void run() { } }");
        Path classes = Sources.compileOne(directory.resolve("app"), "a/A.java",
                "package a; class A { void a() { new b.B().run(); } }", library);

        JdkTools.Deprecations result = new JdkTools().deprecatedForRemoval(classes, List.of());

        assertEquals(new JdkTools.Deprecations(List.of(), List.of("b.B")), result);
        assertEquals(List.of("b.B"), JdkTools.parseDeprecated(
                "Directory classes:\nerror: cannot resolve Methodref b/B.run:()V\n").notFound());
    }

    /** A tool that did not start is an error and not a clean report. */
    @Test
    void noticesThatTheToolDidNotRun() throws IOException {
        assertThrows(AnalysisException.class, () -> JdkTools.parseDeprecated("Error: bad option\n"));
        assertThrows(AnalysisException.class, () -> JdkTools.parseDeprecated(""));

        Path file = Files.writeString(directory.resolve("not-classes.txt"), "text");
        assertThrows(AnalysisException.class, () -> new JdkTools().deprecatedForRemoval(file, List.of()));
    }
}
