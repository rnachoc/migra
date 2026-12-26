package io.github.rnachoc.migra.toolserver.job;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Answers build requests like sandbox/job-runner.sh, with a fixed result and without a sandbox.
 *
 * @author Ignacio Rodriguez Caro
 */
public final class FakeRunner implements AutoCloseable {

    private final Path step;
    private final Thread thread;
    private final List<String> requests = new CopyOnWriteArrayList<>();
    private volatile String log = "";
    private volatile String exit = "0 3";
    private volatile String report = "";

    /** Creates the directories of a step and starts to wait for requests. */
    public FakeRunner(Path step) throws IOException {
        this.step = step;
        for (String directory : List.of("jobs/in", "jobs/out", "runs")) {
            Files.createDirectories(step.resolve(directory));
        }
        thread = Thread.ofVirtual().start(this::serve);
    }

    /** Sets the exit line, the log and the test report of the next builds. */
    public void answer(String newExit, String newLog, String newReport) {
        exit = newExit;
        log = newLog;
        report = newReport;
    }

    /** Returns the requests so far, as they were written. */
    public List<String> requests() {
        return requests;
    }

    /** Looks for requests until it is closed. */
    private void serve() {
        try {
            while (!Thread.currentThread().isInterrupted()) {
                try (DirectoryStream<Path> files = Files.newDirectoryStream(step.resolve("jobs/in"), "*.req")) {
                    for (Path request : files) {
                        serve(request);
                    }
                }
                Thread.sleep(5);
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /** Answers one request. The exit file comes last and at once, as in the real runner. */
    private void serve(Path request) throws IOException {
        String number = request.getFileName().toString().replace(".req", "");
        requests.add(Files.readString(request));
        Files.delete(request);
        if (!report.isEmpty()) {
            Path reports = step.resolve("runs/" + number + "/workspace/app/target/surefire-reports");
            Files.createDirectories(reports);
            Files.writeString(reports.resolve("TEST-x.xml"), report);
        }
        Path out = step.resolve("jobs/out");
        Files.writeString(out.resolve(number + ".log"), log);
        Files.writeString(out.resolve(number + ".tmp"), exit + "\n");
        Files.move(out.resolve(number + ".tmp"), out.resolve(number + ".exit"));
    }

    /** Stops the thread. */
    @Override
    public void close() {
        thread.interrupt();
    }
}
