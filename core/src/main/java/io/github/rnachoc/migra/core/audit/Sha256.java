package io.github.rnachoc.migra.core.audit;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/**
 * SHA-256 of a text, as 64 lowercase hex digits.
 *
 * @author Ignacio Rodriguez Caro
 */
public final class Sha256 {

    /** No instances. */
    private Sha256() {
    }

    /** Hashes the UTF-8 bytes of a text. */
    public static String hex(String text) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("every Java has SHA-256", e);
        }
    }
}
