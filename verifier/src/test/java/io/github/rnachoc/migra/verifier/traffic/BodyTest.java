package io.github.rnachoc.migra.verifier.traffic;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

/**
 * Tests how bytes are kept in a recording.
 *
 * @author Ignacio Rodriguez Caro
 */
class BodyTest {

    /** Keeps UTF-8 as text that a person can read. */
    @Test
    void keepsTextAsText() {
        Body body = Body.of("Begoña".getBytes(StandardCharsets.UTF_8));

        assertEquals("Begoña", body.text());
        assertNull(body.base64());
        assertArrayEquals("Begoña".getBytes(StandardCharsets.UTF_8), body.bytes());
    }

    /** Keeps other bytes without a change. */
    @Test
    void keepsOtherBytesInBase64() {
        byte[] bytes = "Begoña".getBytes(StandardCharsets.ISO_8859_1);
        Body body = Body.of(bytes);

        assertNull(body.text());
        assertArrayEquals(bytes, body.bytes());
    }
}
