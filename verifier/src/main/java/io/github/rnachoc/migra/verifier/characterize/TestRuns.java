package io.github.rnachoc.migra.verifier.characterize;

import io.github.rnachoc.migra.verifier.VerifierException;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The results of the same test classes in some runs, each run in its own JVM and with its own order.
 *
 * @author Ignacio Rodriguez Caro
 */
public final class TestRuns {

    /** The last line of a run in which every class had its turn. */
    private static final String DONE = "done";
    private static final int COLUMNS = 4;

    private final List<Map<String, String[]>> runs;

    /** Keeps the runs. */
    private TestRuns(List<Map<String, String[]>> runs) {
        this.runs = runs;
    }

    /** Reads the files that the test runner wrote. */
    public static TestRuns read(List<Path> files) {
        return new TestRuns(files.stream().map(TestRuns::read).toList());
    }

    /** Reads one file. The last line of a class counts, so a class that stopped the JVM stays as started. */
    private static Map<String, String[]> read(Path file) {
        List<String> lines;
        try {
            lines = Files.readAllLines(file);
        } catch (IOException e) {
            throw new VerifierException("cannot read " + file, e);
        }
        if (lines.isEmpty() || !lines.getLast().equals(DONE)) {
            throw new VerifierException(file.getFileName() + " is not complete");
        }
        Map<String, String[]> results = new HashMap<>();
        for (String line : lines) {
            String[] columns = line.split("\t");
            if (columns.length > 1) {
                results.put(columns[0], columns);
            }
        }
        return results;
    }

    /** Says whether a class passed in every run, with the same number of tests. */
    public boolean isStable(String testClass) {
        return runs.stream().map(run -> run.get(testClass))
                .allMatch(result -> result != null && result.length == COLUMNS && result[1].equals("passed"))
                && runs.stream().map(run -> run.get(testClass)[2]).distinct().count() == 1;
    }

    /** Returns the longest time of a class, in milliseconds. */
    public long slowest(String testClass) {
        return runs.stream().map(run -> run.get(testClass)).filter(result -> result != null && result.length == COLUMNS)
                .mapToLong(result -> Long.parseLong(result[3])).max().orElse(0);
    }
}
