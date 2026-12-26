package io.github.rnachoc.migra.shadow;

import com.sun.net.httpserver.Headers;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Set;

/**
 * A request of a client, with all that the other version needs to get the same one.
 *
 * @param target the path with its query, as the client wrote it
 * @author Ignacio Rodriguez Caro
 */
record Call(String method, String target, Headers headers, byte[] body) {

    private static final Set<String> READS = Set.of("GET", "HEAD", "OPTIONS", "TRACE");

    /** Says whether the request may change data. */
    boolean writes() {
        return !READS.contains(method);
    }

    /** Returns the path without the query. */
    String path() {
        int query = target.indexOf('?');
        return query < 0 ? target : target.substring(0, query);
    }

    /** Returns the name of the user of a basic login, or {@code null}. The password never leaves this method. */
    String user() {
        String login = headers.getFirst("Authorization");
        if (login == null || !login.regionMatches(true, 0, "Basic ", 0, 6)) {
            return null;
        }
        try {
            String text = new String(Base64.getDecoder().decode(login.substring(6).strip()), StandardCharsets.UTF_8);
            int colon = text.indexOf(':');
            return colon < 0 ? null : text.substring(0, colon);
        } catch (IllegalArgumentException _) {
            return null;
        }
    }
}
