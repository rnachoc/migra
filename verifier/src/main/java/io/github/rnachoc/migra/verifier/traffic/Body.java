package io.github.rnachoc.migra.verifier.traffic;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.util.Base64;

/**
 * The bytes of a request or an answer. A recording has to be readable, so they are text when they are UTF-8.
 *
 * @param text   the bytes as text, or {@code null}
 * @param base64 the bytes in Base64 when they are not UTF-8, or {@code null}
 * @author Ignacio Rodriguez Caro
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record Body(String text, String base64) {

    /** Keeps some bytes. */
    public static Body of(byte[] bytes) {
        try {
            return new Body(StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString(), null);
        } catch (CharacterCodingException _) {
            return new Body(null, Base64.getEncoder().encodeToString(bytes));
        }
    }

    /** Returns the bytes. */
    public byte[] bytes() {
        return text == null ? Base64.getDecoder().decode(base64) : text.getBytes(StandardCharsets.UTF_8);
    }
}
