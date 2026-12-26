package io.github.rnachoc.migra.shadow;

import io.github.rnachoc.migra.verifier.traffic.Exchange;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.function.Consumer;
import tools.jackson.databind.json.JsonMapper;

/**
 * Keeps the requests with another answer, in the format of a recording, so that they can become part of the scenario
 * that every later version has to pass. It has the data of clients, so it stays on this machine.
 *
 * @author Ignacio Rodriguez Caro
 */
final class DivergenceFile implements Consumer<Exchange> {

    /** Enough to understand a problem. A version that fails at everything must not fill the disk. */
    static final int MAX_EXCHANGES = 500;
    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final Path file;
    private int written;

    /** Writes to a file, which it creates with the first request. */
    DivergenceFile(Path file) {
        this.file = file;
    }

    @Override
    public void accept(Exchange exchange) {
        if (written++ >= MAX_EXCHANGES) {
            return;
        }
        try {
            Files.writeString(file, JSON.writeValueAsString(exchange) + "\n", StandardOpenOption.CREATE,
                    StandardOpenOption.APPEND);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
