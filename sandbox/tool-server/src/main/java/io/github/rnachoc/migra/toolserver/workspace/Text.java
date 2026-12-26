package io.github.rnachoc.migra.toolserver.workspace;

import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.Optional;

/**
 * The text of a file and its encoding: UTF-8 or, for older files, ISO-8859-1.
 *
 * @author Ignacio Rodriguez Caro
 */
public record Text(String content, Charset charset) {

    /** Returns nothing for a binary file. */
    public static Optional<Text> decode(byte[] bytes) {
        for (byte value : bytes) {
            if (value == 0) {
                return Optional.empty();
            }
        }
        try {
            String content = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString();
            return Optional.of(new Text(content, StandardCharsets.UTF_8));
        } catch (CharacterCodingException e) {
            return Optional.of(new Text(new String(bytes, StandardCharsets.ISO_8859_1), StandardCharsets.ISO_8859_1));
        }
    }
}
