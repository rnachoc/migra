package io.github.rnachoc.migra.verifier.traffic;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.List;
import java.util.SortedMap;

/**
 * What the application answered.
 *
 * @param status  status code, or 0 when there was no answer
 * @param headers values of each header by its name in lower case
 * @param error   why there was no answer, or {@code null}
 * @author Ignacio Rodriguez Caro
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record Answer(int status, SortedMap<String, List<String>> headers, Body body, String error) {

    /** Says whether the status is a success. */
    public boolean succeeded() {
        return status >= 200 && status < 300;
    }
}
