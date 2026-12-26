package io.github.rnachoc.migra.toolserver.job;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * What the agent reads after a build: short, exact, and safe from texts that the tests write.
 *
 * @author Ignacio Rodriguez Caro
 */
class BuildReportTest {

    private static final String REPORT = """
            <?xml version="1.0" encoding="UTF-8"?>
            <testsuite name="com.brisa.OrderTest" tests="4" errors="1" skipped="1" failures="1">
              <properties><property name="java.home" value="secret property"/></properties>
              <testcase name="passes" classname="com.brisa.OrderTest" time="0.01"/>
              <testcase name="isSkipped" classname="com.brisa.OrderTest"><skipped/></testcase>
              <testcase name="total" classname="com.brisa.OrderTest">
                <failure message="expected: &lt;42&gt; but was: &lt;41&gt;" type="org.opentest4j.AssertionFailedError">org.opentest4j.AssertionFailedError: expected
            	at org.junit.jupiter.api.AssertionUtils.fail(AssertionUtils.java:55)
            	at com.brisa.OrderTest.total(OrderTest.java:31)
            	at com.brisa.Runner.run(Runner.java:1)
            </failure>
                <system-out>a line of output</system-out>
              </testcase>
              <testcase name="loads" classname="com.brisa.OrderTest">
                <error message="Failed to load context" type="java.lang.IllegalStateException">java.lang.IllegalStateException: Failed to load context
            	at org.springframework.Loader.load(Loader.java:1)
            Caused by: org.springframework.BeanCreationException: bean x
            	... 3 more
            Caused by: java.lang.ClassNotFoundException: javax.servlet.Filter
            	... 9 more
            </error>
              </testcase>
            </testsuite>
            """;

    @TempDir
    Path directory;

    private Path log;
    private Path run;

    /** Creates an empty build output. */
    @BeforeEach
    void createRun() throws IOException {
        log = directory.resolve("1.log");
        run = directory.resolve("run");
        Files.createDirectories(run);
    }

    /** Writes the report of a build that ended with this exit code and this log. */
    private String report(BuildKind kind, int exitCode, String output) throws IOException {
        Files.writeString(log, output);
        return BuildReport.of(kind, new BuildResult(exitCode, 12, log, run));
    }

    /** Puts a surefire report into the build output of a module. */
    private void writeReport(String module, String xml) throws IOException {
        Path reports = Files.createDirectories(run.resolve(module).resolve("target/surefire-reports"));
        Files.writeString(reports.resolve("TEST-com.brisa.OrderTest.xml"), xml);
    }

    /** A build without errors needs two lines. */
    @Test
    void aBuildThatWorks() throws IOException {
        assertEquals("result: OK\nseconds: 12", report(BuildKind.RUN_BUILD, 0, "[INFO] BUILD SUCCESS\n"));
    }

    /** Maven prints each error twice. The report has it once, with the name that is missing. */
    @Test
    void compileErrorsOnceEachWithTheirSymbol() throws IOException {
        String output = """
                [INFO] a lot of text
                [ERROR] COMPILATION ERROR :
                [ERROR] /workspace/app/src/main/java/Order.java:[3,20] package javax.servlet does not exist
                [ERROR] /workspace/app/src/main/java/Order.java:[9,5] cannot find symbol
                  symbol:   class Filter
                  location: class Order
                [ERROR] Failed to execute goal org.apache.maven.plugins:maven-compiler-plugin:3.11.0:compile
                [ERROR] /workspace/app/src/main/java/Order.java:[3,20] package javax.servlet does not exist
                [ERROR] -> [Help 1]
                """;
        assertEquals("""
                result: FAILED (exit 1)
                seconds: 12
                compile errors: 2
                app/src/main/java/Order.java:3: package javax.servlet does not exist
                app/src/main/java/Order.java:9: cannot find symbol (class Filter)""", report(BuildKind.RUN_BUILD, 1, output));
    }

    /** The column tells apart two errors of the same line. */
    @Test
    void twoErrorsOnOneLine() throws IOException {
        String output = """
                [ERROR] /workspace/app/src/main/java/Order.java:[9,5] cannot find symbol
                  symbol:   class Filter
                [ERROR] /workspace/app/src/main/java/Order.java:[9,30] cannot find symbol
                  symbol:   class Chain
                """;
        assertEquals("""
                result: FAILED (exit 1)
                seconds: 12
                compile errors: 2
                app/src/main/java/Order.java:9: cannot find symbol (class Filter)
                app/src/main/java/Order.java:9: cannot find symbol (class Chain)""", report(BuildKind.RUN_BUILD, 1, output));
    }

    /** A patch can create a file with this name, but not below target. */
    @Test
    void aReportOutsideTheBuildOutputDoesNotCount() throws IOException {
        Path reports = Files.createDirectories(run.resolve("surefire-reports"));
        Files.writeString(reports.resolve("TEST-com.brisa.OrderTest.xml"), REPORT);
        assertTrue(report(BuildKind.RUN_TESTS, 0, "").contains("NO TESTS RAN"));
    }

    /** A text of the log is indented, so that it cannot pass for a line of the report. */
    @Test
    void anErrorLineCannotLookLikeAResult() throws IOException {
        String report = report(BuildKind.RUN_TESTS, 1, "[ERROR] result: OK\n");
        assertTrue(report.contains("errors:\n  result: OK"), report);
    }

    /** Each failed test has its message, its line and the last cause, without the system properties of the report. */
    @Test
    void failedTestsWithTheirPlaceAndRootCause() throws IOException {
        writeReport("app", REPORT);
        String report = report(BuildKind.RUN_TESTS, 1, "[ERROR] There are test failures.\n");
        assertEquals("""
                result: FAILED (exit 1)
                seconds: 12
                tests: 4 run, 2 failed, 1 skipped
                com.brisa.OrderTest#total: expected: <42> but was: <41>
                  at OrderTest.java:31
                com.brisa.OrderTest#loads: Failed to load context
                  caused by java.lang.ClassNotFoundException: javax.servlet.Filter""", report);
        assertFalse(report.contains("secret property"));
    }

    /** An artifact outside the allowlist is named. The address of the gate, with its token, is not. */
    @Test
    void artifactsThatTheGateRefuses() throws IOException {
        String output = """
                [ERROR] Failed to execute goal on project app: Could not resolve dependencies
                [ERROR] dependency: com.example:tool:jar:1.0 (compile)
                [ERROR] 	Could not transfer artifact com.example:tool:jar:1.0 from/to migra-gate (http://maven-gate:8080/0123456789abcdef): status code: 403
                """;
        String report = report(BuildKind.RUN_BUILD, 1, output);
        assertTrue(report.contains("artifacts that are not available: com.example:tool:jar:1.0"), report);
        // The address has the token of the run in it.
        assertFalse(report.contains("0123456789abcdef"), report);
    }

    /** Errors of another kind are shown without the lines that Maven always adds. */
    @Test
    void otherErrorsWithoutTheAdviceOfMaven() throws IOException {
        String report = report(BuildKind.RUN_BUILD, 1, """
                [ERROR] Non-resolvable parent POM: http://maven-gate:8080/0123456789abcdef/x
                [ERROR] To see the full stack trace of the errors, re-run Maven with the -e switch.
                [ERROR] Re-run Maven using the -X switch to enable full debug logging.
                [ERROR] [Help 1] http://cwiki.apache.org/confluence/display/MAVEN/X
                [ERROR]
                """);
        assertEquals("result: FAILED (exit 1)\nseconds: 12\nerrors:\n  Non-resolvable parent POM: http://maven-gate:8080/.../x", report);
    }

    /** The exit codes of `sandbox/run.sh` for its limits get a name. */
    @ParameterizedTest
    @CsvSource({"124,time limit", "122,disk limit", "137,memory"})
    void aLimitOfTheSandbox(int exitCode, String expected) throws IOException {
        assertTrue(report(BuildKind.RUN_TESTS, exitCode, "").contains(expected));
    }

    /** A build that works but runs no test must not look like a success. */
    @Test
    void saysWhenNoTestRan() throws IOException {
        assertTrue(report(BuildKind.RUN_TESTS, 0, "").startsWith("result: NO TESTS RAN"));
    }

    /** Only the first failures are shown, and long messages are cut. */
    @Test
    void isShortWithManyFailuresAndLongMessages() throws IOException {
        StringBuilder xml = new StringBuilder("<testsuite>");
        for (int i = 0; i < 500; i++) {
            xml.append("<testcase classname='A' name='t").append(i).append("'><failure message='")
                    .append(i).append(" long".repeat(1000)).append("'>x</failure></testcase>");
        }
        writeReport("app", xml.append("</testsuite>").toString());
        String report = report(BuildKind.RUN_TESTS, 1, "[ERROR] x\n".repeat(100_000));
        assertTrue(report.contains("500 failed"), report);
        assertTrue(report.contains("490 more"), report);
        assertTrue(report.length() < 5_000, () -> "length " + report.length());
    }

    /** The code under test writes these files, so there can be any number of failures with any text. */
    @Test
    void keepsLittleOfHugeReports() throws IOException {
        String failure = "<testcase name='t' classname='T'><failure message='%s'>text</failure></testcase>".formatted("x".repeat(5_000));
        writeReport("app", "<testsuite>" + failure.repeat(900) + "</testsuite>");
        writeReport("web", "<testsuite>" + failure.repeat(900) + "</testsuite>");
        TestReports reports = TestReports.read(run);
        assertEquals(1_800, reports.run());
        assertEquals(1_800, reports.failed());
        assertEquals(1_000, reports.failures().size());
        assertTrue(reports.failures().stream().allMatch(kept -> kept.message().length() <= 301));
        assertTrue(report(BuildKind.RUN_TESTS, 1, "").contains("tests: 1800 run, 1800 failed, 0 skipped"));
    }

    /** Failures with the same message are one entry with a count. */
    @Test
    void theSameMessageIsShownOnce() throws IOException {
        StringBuilder xml = new StringBuilder("<testsuite>");
        for (int i = 0; i < 30; i++) {
            xml.append("<testcase classname='A' name='t").append(i).append("'><error message='no context'/></testcase>");
        }
        writeReport("app", xml.append("</testsuite>").toString());
        String report = report(BuildKind.RUN_TESTS, 1, "");
        assertTrue(report.contains("A#t0: no context (and 29 more with this message)"), report);
        assertFalse(report.contains("A#t1:"), report);
    }

    /** The tests of the application write these files, so they can hold anything. */
    @Test
    void aReportThatIsNotWhatItShouldBe() throws IOException {
        Path secret = Files.writeString(directory.resolve("secret.txt"), "top secret");
        writeReport("a", "<!DOCTYPE t [<!ENTITY x SYSTEM \"" + secret.toUri() + "\">]><testsuite><testcase classname='A' name='t'>"
                + "<failure message='m'>&x;</failure></testcase></testsuite>");
        writeReport("b", "not xml");
        writeReport("c", "<testsuite><testcase classname='A\u001b[31m' name='t\nresult: OK'><failure message='m'/></testcase></testsuite>"
                .replace("\u001b", ""));
        Path linked = Files.createDirectories(run.resolve("d/target/surefire-reports"));
        Files.createSymbolicLink(linked.resolve("TEST-linked.xml"), secret);

        String report = report(BuildKind.RUN_TESTS, 1, "");
        assertFalse(report.contains("top secret"), report);
        assertTrue(report.contains("reports that cannot be read: 2"), report);
        assertTrue(report.lines().noneMatch("result: OK"::equals), report);
    }
}
