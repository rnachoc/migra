package io.github.rnachoc.migra.verifier.explore;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.rnachoc.migra.verifier.VerifierException;
import io.github.rnachoc.migra.verifier.traffic.Request;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Tests the requests that a person writes.
 *
 * @author Ignacio Rodriguez Caro
 */
class ScenarioFileTest {

    @TempDir
    private Path directory;

    /** Reads a file with this text. */
    private List<Request> read(String yaml) throws IOException {
        return ScenarioFile.read(Files.writeString(directory.resolve("requests.yaml"), yaml));
    }

    /** Reads every part of a request, and turns the body into bytes of its charset. */
    @Test
    void readsARequest() throws IOException {
        Request request = read("""
                requests:
                  - why: imports a name
                    method: POST
                    path: /import?all=true
                    user: boss
                    accept: text/csv
                    content-type: text/plain
                    body-charset: ISO-8859-1
                    body: Begoña
                """).getFirst();

        assertEquals("POST /import?all=true boss text/csv text/plain imports a name", String.join(" ", request.method(),
                request.path(), request.user(), request.accept(), request.contentType(), request.why()));
        assertArrayEquals("Begoña".getBytes(StandardCharsets.ISO_8859_1), request.body().bytes());
    }

    /** Uses UTF-8 when the file says nothing, and no body when there is none. */
    @Test
    void usesDefaults() throws IOException {
        List<Request> requests = read("""
                requests:
                  - {why: one, method: POST, path: /a, body: "ñ"}
                  - {why: two, method: GET, path: /b}
                """);

        assertEquals("ñ", requests.getFirst().body().text());
        assertNull(requests.getLast().body());
    }

    /** Refuses a file with a mistake, and names the file. */
    @ParameterizedTest
    @ValueSource(strings = {"", "requests:", "requests: [{method: GET, path: /a}]", "requests: [{why: a, path: /a}]",
            "requests: [{why: a, method: GET, path: a}]", "requests: [{why: a, method: GET, path: /a b}]", "requests: [{why: a, method: GET, path: /a, usr: b}]",
            "requests: [{why: a, method: GET, path: /a, body: b, body-charset: none}]", "other: []", "requests: ["})
    void refusesAMistake(String yaml) {
        VerifierException error = assertThrows(VerifierException.class, () -> read(yaml));

        assertTrue(error.getMessage().contains("requests.yaml"), error.getMessage());
    }

    /** Says that a file is not there. */
    @Test
    void refusesAMissingFile() {
        assertThrows(VerifierException.class, () -> ScenarioFile.read(directory.resolve("none.yaml")));
    }
}
