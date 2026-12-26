package io.github.rnachoc.migra.core.tools;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.rnachoc.migra.core.gate.Facts;
import io.github.rnachoc.migra.core.workflow.Publication;
import io.github.rnachoc.migra.core.workflow.StepAttempt;
import io.github.rnachoc.migra.core.workflow.StepTools;
import io.temporal.testing.TestActivityEnvironment;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Plays the part of the script on the host.
 *
 * @author Ignacio Rodriguez Caro
 */
class JobDirectoryToolsTest {

    private static final UUID RUN = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final String NAME = RUN + "_java-11_2";
    private static final StepAttempt ATTEMPT = new StepAttempt(RUN, "dev-0", "java-11", 2, null, 8, 11);

    @TempDir
    private Path directory;
    private TestActivityEnvironment environment;
    private StepTools tools;

    /** Creates the tools inside a test activity, because they send heartbeats. */
    @BeforeEach
    void start() throws IOException {
        environment = TestActivityEnvironment.newInstance();
        environment.registerActivitiesImplementations(new JobDirectoryTools(directory, Duration.ofMillis(10)));
        tools = environment.newActivityStub(StepTools.class);
        Files.createDirectories(directory.resolve("out"));
    }

    /** Ends the test activity. */
    @AfterEach
    void stop() {
        environment.close();
    }

    /** Writes an answer. */
    private void answer(String text) throws IOException {
        Files.writeString(directory.resolve("out").resolve(NAME + ".facts"), text);
    }

    /** The request has every field on its own line, and the answer becomes facts. */
    @Test
    void asksAndReads() throws IOException {
        answer("build.exit_status 0\ntests.run 67\n");

        assertThat(tools.run(ATTEMPT)).isEqualTo(Facts.of(Map.of("build.exit_status", 0L, "tests.run", 67L)));
        assertThat(directory.resolve("in").resolve(NAME + ".req")).hasContent("""
                run=00000000-0000-0000-0000-000000000001
                target=dev-0
                step=java-11
                attempt=2
                base=-
                java_before=8
                java_after=11
                """);
    }

    /** Temporal can call again after a restart. The work is asked for only once. */
    @Test
    void asksOnlyOnce() throws IOException {
        answer("build.exit_status 0\n");
        tools.run(ATTEMPT);
        Files.delete(directory.resolve("in").resolve(NAME + ".req"));

        tools.run(ATTEMPT);

        try (Stream<Path> requests = Files.list(directory.resolve("in"))) {
            assertThat(requests).isEmpty();
        }
    }

    /** A pull request has its own request, and only its number comes back. */
    @Test
    void asksForAPullRequest() throws IOException {
        Files.writeString(directory.resolve("out").resolve(RUN + "_java-11_pr.facts"), "pull_request.number 7\n");

        assertThat(tools.publish(new Publication(RUN, "dev-0", "java-11", 2, "junit-5", List.of("a", "b"))))
                .isEqualTo(7);
        assertThat(directory.resolve("in").resolve(RUN + "_java-11_pr.req")).hasContent("""
                run=00000000-0000-0000-0000-000000000001
                target=dev-0
                step=java-11
                attempt=2
                base=junit-5
                warnings=a,b
                """);
    }

    /** An empty answer means that there is no pull request. */
    @Test
    void anAnswerWithoutANumberIsAnError() throws IOException {
        Files.writeString(directory.resolve("out").resolve(RUN + "_java-11_pr.facts"), "");
        Publication publication = new Publication(RUN, "dev-0", "java-11", 1, null, List.of());

        assertThatThrownBy(() -> tools.publish(publication)).isInstanceOf(RuntimeException.class);
    }

    /** The script reads output of builds, so its answer is checked too. */
    @ParameterizedTest
    @ValueSource(strings = {"tests.run", "tests.run x", "tests.run 1 2", "Tests.run 1", "tests.run 1\ntests.run 2",
            "tests.run 1234567890123456", "tests 1"})
    void refusesAnswersThatAreNotFacts(String text) throws IOException {
        answer(text);

        assertThatThrownBy(() -> tools.run(ATTEMPT)).isInstanceOf(RuntimeException.class);
    }

    /** An endless answer does not fill the memory. */
    @Test
    void refusesALongAnswer() throws IOException {
        answer("a.b 1\n".repeat(5000));

        assertThatThrownBy(() -> tools.run(ATTEMPT)).isInstanceOf(RuntimeException.class);
    }
}
