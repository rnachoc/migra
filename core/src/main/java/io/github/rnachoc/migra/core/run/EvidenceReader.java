package io.github.rnachoc.migra.core.run;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

/**
 * Reads the evidence that the step runner leaves next to the facts of an attempt.
 *
 * @author Ignacio Rodriguez Caro
 */
@Component
class EvidenceReader {

    private static final long MOST_BYTES = 16L * 1024 * 1024;

    private final Path directory;
    private final JsonMapper json;

    /** Spring passes the directory that core shares with the step runner. */
    EvidenceReader(@Value("${migra.jobs-dir}") Path directory, JsonMapper json) {
        this.directory = directory;
        this.json = json;
    }

    /** Returns the evidence of an attempt, or nothing if the step runner left none. The step is one of the plan. */
    Optional<Evidence> read(UUID run, String step, int attempt) {
        Path file = directory.resolve("out")
                .resolve("%s_%s_%d.json".formatted(run, PlanReader.requireName(step), attempt));
        try {
            if (!Files.isRegularFile(file) || Files.size(file) > MOST_BYTES) {
                return Optional.empty();
            }
            return Optional.of(json.readValue(Files.readAllBytes(file), Evidence.class));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
