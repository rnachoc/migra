package io.github.rnachoc.migra.verifier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Runs the commands that filter the proposed tests.
 *
 * @author Ignacio Rodriguez Caro
 */
class CharacterizationCommandsTest {

    private static final String MUTATION = "<mutation detected='%s'><mutatedClass>a.B</mutatedClass>"
            + "<killingTests>%s</killingTests></mutation>";

    @TempDir
    private Path directory;
    private final ByteArrayOutputStream out = new ByteArrayOutputStream();
    private final ByteArrayOutputStream err = new ByteArrayOutputStream();

    /** Writes the files of two proposed tests, of which one kills a mutant. */
    @BeforeEach
    void writeFiles() throws IOException {
        write("run", "GoodTest\tpassed\t1\t10", "SlowTest\tpassed\t1\t9000", "BadTest\tfailed\t1\t1", "done");
        write("tests", "GoodTest", "SlowTest", "BadTest");
        write("none");
        write("before.xml", "<mutations>", MUTATION.formatted("false", ""), "</mutations>");
        write("after.xml", "<mutations>", MUTATION.formatted("true", "GoodTest.a(GoodTest)"), "</mutations>");
    }

    /** Writes a file with some lines. */
    private void write(String name, String... lines) throws IOException {
        Files.write(directory.resolve(name), List.of(lines));
    }

    /** Returns the path of a file. */
    private String file(String name) {
        return directory.resolve(name).toString();
    }

    /** Runs a command and returns its status. */
    private int run(String... arguments) {
        return VerifierApplication.run(arguments, new PrintStream(out), new PrintStream(err));
    }

    /** Calculates the score with a list of kept tests. */
    private int score(String kept, String after) {
        return run("score", "--proposed", file("tests"), "--compiled", file("tests"), "--stable", file("tests"), "--kept",
                file(kept), "--slow", file("none"), "--before", file("before.xml"), "--after", file(after), "--out",
                file("report.json"));
    }

    /** Leaves out the classes that failed and, with a limit, the slow ones. */
    @Test
    void keepsTheClassesThatPassed() throws IOException {
        assertEquals(0, run("passed", "--runs", file("run"), "--tests", file("tests"), "--out", file("stable")));
        assertEquals(List.of("GoodTest", "SlowTest"), Files.readAllLines(directory.resolve("stable")));

        assertEquals(0, run("passed", "--runs", file("run"), "--tests", file("tests"), "--max-millis", "2000", "--out",
                file("fast")));
        assertEquals(List.of("GoodTest"), Files.readAllLines(directory.resolve("fast")));
    }

    /** Writes the chosen classes with the number of mutants that each one adds. */
    @Test
    void selectsTheClassesThatRaiseTheScore() throws IOException {
        assertEquals(0, run("select", "--mutations", file("after.xml"), "--tests", file("tests"), "--out", file("kept")));

        assertEquals(List.of("GoodTest\t1"), Files.readAllLines(directory.resolve("kept")));
        assertTrue(out.toString().contains("1 of 3 test classes raise the mutation score"), out.toString());
    }

    /** Writes both scores. */
    @Test
    void writesTheReport() throws IOException {
        assertEquals(0, score("tests", "after.xml"), err::toString);

        assertTrue(out.toString().contains("0.0% before (0 of 1), 100.0% after (1 of 1)"), out.toString());
        assertTrue(Files.readString(directory.resolve("report.json")).replace(" ", "").contains("\"kept\":3"));
    }

    /** Fails when the kept tests do not raise the score in the last run. */
    @Test
    void refusesKeptTestsThatAddNothing() {
        assertEquals(VerifierApplication.FAILED, score("tests", "before.xml"));
        assertEquals(0, score("none", "before.xml"), err::toString);
    }

    /** Fails when a file is missing. */
    @Test
    void refusesAMissingFile() {
        assertEquals(VerifierApplication.FAILED, score("missing", "after.xml"));
        assertTrue(err.toString().contains("cannot read"), err.toString());
    }
}
