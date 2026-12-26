package io.github.rnachoc.migra.verifier.traffic;

import io.github.rnachoc.migra.verifier.VerifierException;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

/**
 * The file format of recorded traffic: one exchange per line, as JSON.
 *
 * @author Ignacio Rodriguez Caro
 */
public final class Recording {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    /** Not meant to be created. */
    private Recording() {
    }

    /** Writes a recording. */
    public static void write(Path file, List<Exchange> exchanges) {
        try {
            Files.write(file, exchanges.stream().map(JSON::writeValueAsString).toList());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** Reads a recording, or fails with the number of the line that is wrong. */
    public static List<Exchange> read(Path file) {
        List<Exchange> exchanges = new ArrayList<>();
        try {
            for (String line : Files.readAllLines(file)) {
                Exchange exchange = JSON.readValue(line, Exchange.class);
                if (exchange.request() == null || exchange.answer() == null || exchange.answer().body() == null) {
                    throw new VerifierException(file.getFileName() + ": line " + (exchanges.size() + 1) + " is not complete");
                }
                exchanges.add(exchange);
            }
        } catch (JacksonException e) {
            throw new VerifierException(file.getFileName() + ": line " + (exchanges.size() + 1) + " is not an exchange", e);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        if (exchanges.isEmpty()) {
            throw new VerifierException(file.getFileName() + " has no exchange");
        }
        return List.copyOf(exchanges);
    }
}
