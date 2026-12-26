package io.github.rnachoc.migra.toolserver.job;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Asks the host for a build, through files. This process has no access to Docker: it writes a request to `jobs/in`,
 * and sandbox/job-runner.sh checks it again, runs it in the sandbox and writes the answer to `jobs/out`.
 *
 * @author Ignacio Rodriguez Caro
 */
public final class JobQueue {

    private static final Duration POLL = Duration.ofMillis(100);
    private static final Pattern NUMBERED = Pattern.compile("(\\d{1,9})\\.(?:req|log|exit)");
    private static final Pattern ANSWER = Pattern.compile("(\\d{1,3}) (\\d{1,6})");

    private final Path in;
    private final Path out;
    private final Path runs;
    private final Duration timeout;
    private volatile boolean closed;

    /** @param timeout longer than the time limit of the sandbox, which should stop the run first */
    public JobQueue(Path step, Duration timeout) {
        this.in = step.resolve("jobs/in");
        this.out = step.resolve("jobs/out");
        this.runs = step.resolve("runs");
        this.timeout = timeout;
    }

    /** @param filter a checked test filter, or an empty text for all tests */
    public synchronized BuildResult run(BuildKind kind, String filter) {
        try {
            long number = Math.max(highestNumber(in), highestNumber(out)) + 1;
            Path request = in.resolve(number + ".req");
            Path temporary = in.resolve(number + ".tmp");
            Files.writeString(temporary, "kind=%s\nfilter=%s\n".formatted(kind.id(), filter));
            Files.move(temporary, request, StandardCopyOption.ATOMIC_MOVE);
            Path answer = out.resolve(number + ".exit");
            waitFor(answer, request);
            return read(number, answer);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** Ends the wait for a build. The sandbox stops the build itself when this process is gone. */
    public void close() {
        closed = true;
    }

    /** Waits until the answer is there. Takes the request back when it is late or the queue is closed. */
    private void waitFor(Path answer, Path request) throws IOException {
        long deadline = System.nanoTime() + timeout.toNanos();
        while (!Files.exists(answer)) {
            boolean late = System.nanoTime() > deadline;
            if (closed || late) {
                Files.deleteIfExists(request);
                throw new BuildServiceException(late ? "no answer in " + timeout.toSeconds() + " seconds" : "closed");
            }
            try {
                Thread.sleep(POLL);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new BuildServiceException("interrupted");
            }
        }
    }

    /** Reads the answer of the runner, and tells a failed build from one that never started. */
    private BuildResult read(long number, Path answer) throws IOException {
        Matcher parts = ANSWER.matcher(Files.readString(answer, StandardCharsets.US_ASCII).strip());
        if (!parts.matches()) {
            throw new BuildServiceException("the answer is not valid");
        }
        int exitCode = Integer.parseInt(parts.group(1));
        // sandbox/run.sh ends with 64 to 68 when it refuses, the runner with 70, and Docker with 125 to 127.
        if (exitCode >= 64 && exitCode <= 70 || exitCode >= 125 && exitCode <= 127) {
            throw new BuildServiceException("the sandbox did not start, exit " + exitCode);
        }
        return new BuildResult(exitCode, Long.parseLong(parts.group(2)), out.resolve(number + ".log"),
                runs.resolve(number + "/workspace"));
    }

    /** Returns the highest number in the file names of a directory, so that no number is used twice. */
    private static long highestNumber(Path directory) throws IOException {
        try (Stream<Path> files = Files.list(directory)) {
            return files.map(file -> NUMBERED.matcher(file.getFileName().toString()))
                    .filter(Matcher::matches)
                    .mapToLong(name -> Long.parseLong(name.group(1)))
                    .max()
                    .orElse(0);
        }
    }
}
