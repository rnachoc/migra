package io.github.rnachoc.migra.observer;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;
import org.junit.Ignore;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

/**
 * Tests the results that the runner writes, also after a run that stopped half way.
 *
 * @author Ignacio Rodriguez Caro
 */
public class TestRunnerTest {

    /** The directory of the results. */
    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    /**
     * Passes.
     *
     * @author Ignacio Rodriguez Caro
     */
    public static class Good {

        /** Checks nothing. */
        @Test
        public void passes() {
        }
    }

    /**
     * Fails.
     *
     * @author Ignacio Rodriguez Caro
     */
    public static class Bad {

        /** Always fails. */
        @Test
        public void fails() {
            fail("always");
        }
    }

    /**
     * Has a test that does not run.
     *
     * @author Ignacio Rodriguez Caro
     */
    public static class Skipped {

        /** Checks nothing. */
        @Test
        public void passes() {
        }

        /** Never runs. */
        @Ignore
        @Test
        public void ignored() {
        }
    }

    /** Runs classes and returns the lines without the time. */
    private List<String> run(Path results, String... names) throws IOException {
        TestRunner.run(Arrays.asList(names), results, 1);
        return Files.readAllLines(results).stream().map(line -> line.replaceAll("\t\\d+$", ""))
                .filter(line -> !line.endsWith("started")).sorted().collect(Collectors.toList());
    }

    /** Only a class whose tests all ran and passed counts as passed. */
    @Test
    public void writesTheStatus() throws IOException {
        assertEquals(Arrays.asList(Bad.class.getName() + "\tfailed\t1", Good.class.getName() + "\tpassed\t1",
                Skipped.class.getName() + "\tfailed\t1", "does.not.Exist\tfailed\t0", TestRunner.DONE).stream().sorted()
                        .collect(Collectors.toList()),
                run(folder.getRoot().toPath().resolve("r"), Good.class.getName(), Bad.class.getName(),
                        Skipped.class.getName(), "does.not.Exist"));
    }

    /** Goes on after the class that stopped the JVM, and does not run it again. */
    @Test
    public void goesOnAfterACrash() throws IOException {
        Path results = folder.newFile().toPath();
        Files.write(results, Arrays.asList(Bad.class.getName() + "\tstarted"));

        assertEquals(Arrays.asList(TestRunner.DONE, Good.class.getName() + "\tpassed\t1").stream().sorted()
                .collect(Collectors.toList()), run(results, Good.class.getName(), Bad.class.getName()));
        assertTrue(Files.readAllLines(results).contains(Bad.class.getName() + "\tstarted"));
    }
}
