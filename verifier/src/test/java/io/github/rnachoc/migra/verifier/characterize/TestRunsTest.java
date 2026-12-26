package io.github.rnachoc.migra.verifier.characterize;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.rnachoc.migra.verifier.VerifierException;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Tests which classes passed in every run.
 *
 * @author Ignacio Rodriguez Caro
 */
class TestRunsTest {

    @TempDir
    private Path directory;

    /** Writes the results of one run. */
    private Path run(String name, String... lines) throws IOException {
        return Files.write(directory.resolve(name), List.of(lines));
    }

    /** Asks for the same result in every run. */
    @Test
    void wantsEveryRun() throws IOException {
        TestRuns runs = TestRuns.read(List.of(
                run("1", "A\tstarted", "A\tpassed\t2\t10", "B\tpassed\t1\t5", "C\tpassed\t1\t5", "D\tstarted", "E\tpassed\t2\t1",
                        "done"),
                run("2", "A\tpassed\t2\t30", "B\tfailed\t1\t5", "D\tpassed\t1\t1", "E\tpassed\t1\t1", "done")));

        assertTrue(runs.isStable("A"));
        assertFalse(runs.isStable("B"), "failed once");
        assertFalse(runs.isStable("C"), "is missing in one run");
        assertFalse(runs.isStable("D"), "stopped the JVM once");
        assertFalse(runs.isStable("E"), "had another number of tests");
        assertFalse(runs.isStable("F"), "never ran");
        assertEquals(30, runs.slowest("A"));
        assertEquals(0, runs.slowest("F"));
    }

    /** Refuses a run that stopped half way, because the missing classes would look like failures of their own. */
    @Test
    void refusesARunThatIsNotComplete() throws IOException {
        List<Path> half = List.of(run("half", "A\tpassed\t1\t1"));
        List<Path> empty = List.of(run("empty"));
        List<Path> missing = List.of(directory.resolve("missing"));

        assertThrows(VerifierException.class, () -> TestRuns.read(half));
        assertThrows(VerifierException.class, () -> TestRuns.read(empty));
        assertThrows(VerifierException.class, () -> TestRuns.read(missing));
    }
}
