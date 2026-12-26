package io.github.rnachoc.migra.verifier.traffic;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.rnachoc.migra.verifier.VerifierException;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Tests the file format of the recorded traffic.
 *
 * @author Ignacio Rodriguez Caro
 */
class RecordingTest {

    @TempDir
    private Path directory;

    /** Reads what it wrote, with one line for each exchange and without empty fields. */
    @Test
    void readsWhatItWrote() throws IOException {
        Path file = directory.resolve("recording.jsonl");
        Exchange exchange = new Exchange(
                new Request("0001", "POST", "/a?b=c", "boss", null, "text/plain", Body.of("x\ny".getBytes()), "tries"),
                new Answer(200, new TreeMap<>(Map.of("content-type", List.of("text/plain"))), Body.of(new byte[]{-1}),
                        null), null);

        Recording.write(file, List.of(exchange, exchange));

        // The bytes in Base64 come back as the same record, so the exchanges are equal.
        assertEquals(List.of(exchange, exchange), Recording.read(file));
        assertEquals(2, Files.readAllLines(file).size());
        assertFalse(Files.readString(file).contains("null"));
    }

    /** Says which line is wrong. */
    @Test
    void saysWhichLineIsWrong() throws IOException {
        Path file = directory.resolve("recording.jsonl");
        Files.writeString(file, """
                {"request":{"id":"1"},"answer":{"status":200,"headers":{},"body":{"text":""}}}
                {oops
                """);

        VerifierException error = assertThrows(VerifierException.class, () -> Recording.read(file));

        assertTrue(error.getMessage().contains("line 2"), error.getMessage());
    }

    /** Does not go on with a line that lacks a part. */
    @ParameterizedTest
    @ValueSource(strings = {"{}", "{\"request\":{\"id\":\"1\"}}", "{\"request\":{},\"answer\":{\"status\":200}}"})
    void refusesAnIncompleteLine(String line) throws IOException {
        Path file = Files.writeString(directory.resolve("recording.jsonl"), line + "\n");

        assertThrows(VerifierException.class, () -> Recording.read(file));
    }

    /** Does not take an empty file for a scenario without differences. */
    @Test
    void refusesAnEmptyFile() throws IOException {
        Path file = Files.createFile(directory.resolve("empty.jsonl"));

        assertThrows(VerifierException.class, () -> Recording.read(file));
    }
}
