package io.github.rnachoc.migra.core.run;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.json.JsonMapper;

/**
 * Reads plans, good and bad.
 *
 * @author Ignacio Rodriguez Caro
 */
class PlanReaderTest {

    @TempDir
    private Path directory;
    private PlanReader reader;

    /** Creates the reader. */
    @BeforeEach
    void createReader() {
        reader = new PlanReader(directory, JsonMapper.builder().build());
    }

    /** Writes the plan of an application. */
    private void plan(String target, String steps) throws IOException {
        Files.writeString(Files.createDirectories(directory.resolve(target)).resolve("plan.json"),
                "{\"schema\":1,\"steps\":[" + steps + "]}");
    }

    /** The steps come in the order of the file. */
    @Test
    void readsSteps() throws IOException {
        plan("dev-0", """
                {"id":"spring-5.3","java_before":8,"java_after":8,"depends_on":[]},
                {"id":"java-11","java_before":8,"java_after":11,"depends_on":[{"step":"spring-5.3","reason":"x"}]}""");

        assertThat(reader.read("dev-0")).contains(List.of(new PlannedStep("spring-5.3", 8, 8, List.of()),
                new PlannedStep("java-11", 8, 11, List.of("spring-5.3"))));
        assertThat(reader.read("dev-1")).isEmpty();
    }

    /** The name of an application becomes part of a path. */
    @ParameterizedTest
    @ValueSource(strings = {"../dev-0", "", "a/b", ".", "..", "A", "-x", "a b"})
    void refusesNames(String name) {
        assertThatIllegalArgumentException().isThrownBy(() -> reader.read(name));
    }

    /** A plan that cannot be right does not start a run. */
    @ParameterizedTest
    @ValueSource(strings = {
            "",
            "{\"id\":\"$(ls)\",\"java_before\":8,\"java_after\":8}",
            "{\"id\":\"a\",\"java_before\":7,\"java_after\":8}",
            "{\"id\":\"a\",\"java_before\":8,\"java_after\":8,\"depends_on\":[{\"step\":\"b\"}]}",
            "{\"id\":\"a\",\"java_before\":8,\"java_after\":8},{\"id\":\"a\",\"java_before\":8,\"java_after\":8}"})
    void refusesPlans(String steps) throws IOException {
        plan("dev-0", steps);

        assertThatIllegalArgumentException().isThrownBy(() -> reader.read("dev-0"));
    }
}
