package io.github.rnachoc.migra.verifier.traffic;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * One HTTP request of a scenario. The password of the user is never part of it.
 *
 * @param id          position in the scenario, which decides the order
 * @param path        path and query, encoded
 * @param user        name of the user that sends it, or {@code null} for nobody
 * @param accept      value of {@code Accept}, or {@code null} for any type
 * @param contentType type of the body, or {@code null}
 * @param body        what it sends, or {@code null}
 * @param why         what the request is for, in words
 * @author Ignacio Rodriguez Caro
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record Request(String id, String method, String path, String user, String accept, String contentType, Body body,
                      String why) {

    /** Returns the same request with another position. */
    public Request withId(String newId) {
        return new Request(newId, method, path, user, accept, contentType, body, why);
    }
}
