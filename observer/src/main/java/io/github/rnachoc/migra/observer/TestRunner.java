package io.github.rnachoc.migra.observer;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import org.junit.runner.JUnitCore;
import org.junit.runner.Result;
import org.junit.runner.notification.Failure;

/**
 * Runs JUnit 4 test classes in a random order and writes one line for each one. The file grows while the tests run, so a
 * test that stops the JVM is known: it has a start and no result. Another run with the same file goes on after it.
 *
 * @author Ignacio Rodriguez Caro
 */
public final class TestRunner {

    /** The last line of a file when every class had its turn. */
    static final String DONE = "done";

    /** Not meant to be created. */
    private TestRunner() {
    }

    /**
     * Runs the classes that have no line yet.
     *
     * @param arguments a file with one class name in each line, the file for the results, and a number for the order
     */
    public static void main(String[] arguments) throws IOException {
        List<String> classes = Files.readAllLines(Paths.get(arguments[0]), StandardCharsets.UTF_8);
        run(classes, Paths.get(arguments[1]), Long.parseLong(arguments[2]));
        // Threads of the application may still be there.
        System.exit(0);
    }

    /** Runs the classes and writes the results: the name, the status, the number of tests and the milliseconds. */
    static void run(List<String> classes, Path results, long order) throws IOException {
        List<String> waiting = new ArrayList<String>(classes);
        if (Files.exists(results)) {
            for (String line : Files.readAllLines(results, StandardCharsets.UTF_8)) {
                waiting.remove(line.split("\t")[0]);
            }
        }
        Collections.shuffle(waiting, new Random(order));
        for (String name : waiting) {
            append(results, name + "\tstarted");
            append(results, name + "\t" + run(name));
        }
        append(results, DONE);
    }

    /** Runs one class and describes the result. */
    private static String run(String name) {
        try {
            Result result = new JUnitCore().run(Class.forName(name));
            for (Failure failure : result.getFailures()) {
                System.out.println(failure.getDescription() + ": " + failure.getException());
            }
            boolean passed = result.wasSuccessful() && result.getRunCount() > 0 && result.getIgnoreCount() == 0;
            return (passed ? "passed" : "failed") + "\t" + result.getRunCount() + "\t" + result.getRunTime();
        } catch (ClassNotFoundException | LinkageError e) {
            return "failed\t0\t0";
        }
    }

    /** Adds a line to the file at once. */
    private static void append(Path file, String line) throws IOException {
        Files.write(file, Collections.singletonList(line), StandardCharsets.UTF_8, StandardOpenOption.CREATE,
                StandardOpenOption.APPEND);
    }
}
