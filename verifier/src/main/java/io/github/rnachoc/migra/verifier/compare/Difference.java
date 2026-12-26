package io.github.rnachoc.migra.verifier.compare;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * One part of an answer that is not the same.
 *
 * @param where    the status, a header, a place in a JSON body or a line of a text
 * @param expected what the legacy application answered, or {@code null} when it had nothing there
 * @param actual   what the other one answered, or {@code null} when it has nothing there
 * @author Ignacio Rodriguez Caro
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record Difference(String where, String expected, String actual) {

    private static final int MAX_TEXT = 200;

    /** Creates a difference with the start of each value. */
    static Difference of(String where, String expected, String actual) {
        return new Difference(where, shorten(expected), shorten(actual));
    }

    /** Cuts a long value. */
    private static String shorten(String value) {
        return value == null || value.length() <= MAX_TEXT ? value : value.substring(0, MAX_TEXT) + "...";
    }
}
