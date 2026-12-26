package io.github.rnachoc.migra.toolserver.job;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.locks.LockSupport;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * The files between the tool server and the script that starts the sandbox.
 *
 * @author Ignacio Rodriguez Caro
 */
class JobQueueTest {

    @TempDir
    Path step;

    /** Each request has its own number, and the answer is found by that number. */
    @Test
    void sendsARequestAndReadsTheAnswer() throws IOException {
        try (FakeRunner runner = new FakeRunner(step)) {
            JobQueue queue = new JobQueue(step, Duration.ofSeconds(10));
            runner.answer("1 42", "text", "");

            BuildResult result = queue.run(BuildKind.RUN_TESTS, "OrderTest#total*");
            queue.run(BuildKind.RUN_BUILD, "");

            assertEquals(new BuildResult(1, 42, step.resolve("jobs/out/1.log"), step.resolve("runs/1/workspace")), result);
            assertEquals(List.of("kind=run_tests\nfilter=OrderTest#total*\n", "kind=run_build\nfilter=\n"), runner.requests());
        }
    }

    /** A log without an answer is a build that is still running for somebody who no longer waits. */
    @ParameterizedTest
    @ValueSource(strings = {"7.exit", "7.log"})
    void neverUsesANumberAgainAfterARestart(String file) throws IOException {
        try (FakeRunner runner = new FakeRunner(step)) {
            Files.writeString(step.resolve("jobs/out").resolve(file), "0 1\n");
            BuildResult result = new JobQueue(step, Duration.ofSeconds(10)).run(BuildKind.RUN_BUILD, "");
            assertEquals(step.resolve("jobs/out/8.log"), result.log());
            assertEquals(1, runner.requests().size());
        }
    }

    /** Without a runner, the wait ends and the request is taken back. */
    @Test
    void failsWithoutAnAnswer() throws IOException {
        Files.createDirectories(step.resolve("jobs/in"));
        Files.createDirectories(step.resolve("jobs/out"));
        JobQueue queue = new JobQueue(step, Duration.ofMillis(50));
        assertThrows(BuildServiceException.class, () -> queue.run(BuildKind.RUN_BUILD, ""));
        // The request is taken back, so a runner that comes late does not build an old version.
        try (var requests = Files.list(step.resolve("jobs/in"))) {
            assertTrue(requests.findAny().isEmpty());
        }
    }

    /** Closing the queue ends a wait at once, and no request is sent after it. */
    @Test
    void stopsWaitingWhenItIsClosed() throws Exception {
        Files.createDirectories(step.resolve("jobs/in"));
        Files.createDirectories(step.resolve("jobs/out"));
        JobQueue queue = new JobQueue(step, Duration.ofMinutes(5));
        Thread.ofVirtual().start(() -> {
            LockSupport.parkNanos(Duration.ofMillis(200).toNanos());
            queue.close();
        });
        assertTimeoutPreemptively(Duration.ofSeconds(10),
                () -> assertThrows(BuildServiceException.class, () -> queue.run(BuildKind.RUN_BUILD, "")));
        assertThrows(BuildServiceException.class, () -> queue.run(BuildKind.RUN_BUILD, ""));
    }

    /** An exit code of the sandbox itself, or an answer that makes no sense, is not the result of a build. */
    @Test
    void failsWhenTheSandboxDidNotStart() throws IOException {
        try (FakeRunner runner = new FakeRunner(step)) {
            JobQueue queue = new JobQueue(step, Duration.ofSeconds(10));
            for (String exit : List.of("68 0", "125 1", "70 0", "x", "")) {
                runner.answer(exit, "", "");
                assertThrows(BuildServiceException.class, () -> queue.run(BuildKind.RUN_BUILD, ""), exit);
            }
        }
    }
}
