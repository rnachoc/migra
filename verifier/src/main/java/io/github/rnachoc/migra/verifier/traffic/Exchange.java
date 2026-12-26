package io.github.rnachoc.migra.verifier.traffic;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * A request with its answer.
 *
 * @param unstable why the answer cannot be compared, or {@code null} when it can
 * @author Ignacio Rodriguez Caro
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record Exchange(Request request, Answer answer, String unstable) {
}
