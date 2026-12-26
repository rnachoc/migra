package io.github.rnachoc.migra.core.run;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.json.JsonMapper;

/**
 * Tests of the evidence that the step runner leaves.
 *
 * @author Ignacio Rodriguez Caro
 */
class EvidenceReaderTest {

    private static final UUID RUN = UUID.fromString("11111111-2222-4333-8444-555555555555");

    @TempDir
    private Path directory;
    private EvidenceReader reader;

    /** Leaves the evidence of the second attempt. */
    @BeforeEach
    void leaveEvidence() throws IOException {
        Files.writeString(Files.createDirectories(directory.resolve("out")).resolve(RUN + "_log4j-2_2.json"), """
                {"recipes":["r"],"files":["pom.xml"],"testsFailed":[],"testsLost":[],"advisoriesAdded":[],
                "advisoriesFixed":[],"diagnosis":["done"],"agent":[{"time":1.5,"event":"RULE"}],
                "answers":[{"request":"GET /a","differences":[{"where":"status","before":"200","after":null}]}]}""");
        reader = new EvidenceReader(directory, JsonMapper.builder().build());
    }

    /** Every part arrives, also a side that is not there. */
    @Test
    void readsAnAttempt() {
        Evidence evidence = reader.read(RUN, "log4j-2", 2).orElseThrow();

        assertThat(evidence.answers()).singleElement().satisfies(answer -> {
            assertThat(answer.request()).isEqualTo("GET /a");
            assertThat(answer.differences()).containsExactly(new Evidence.Difference("status", "200", null));
        });
        assertThat(evidence.agent()).singleElement().satisfies(it -> assertThat(it).containsEntry("event", "RULE"));
    }

    /** An attempt without evidence is not an error. */
    @Test
    void anAttemptMayHaveNone() {
        assertThat(reader.read(RUN, "log4j-2", 1)).isEmpty();
    }

    /** A name that leaves the directory is refused before it becomes a path. */
    @Test
    void refusesAPath() {
        assertThatThrownBy(() -> reader.read(RUN, "../log4j-2", 2)).isInstanceOf(IllegalArgumentException.class);
    }
}
