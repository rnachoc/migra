package io.github.rnachoc.migra.verifier.endpoint;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Tests the paths with variables.
 *
 * @author Ignacio Rodriguez Caro
 */
class EndpointTest {

    private final Endpoint lines = new Endpoint("GET", "/orders/{id:[0-9]+}/lines/{line}", List.of(), "", false);

    /** Puts a text in the place of each variable, also when it has the signs of a replacement. */
    @Test
    void fillsTheVariables() {
        assertEquals("/orders/<id>/lines/<line>", lines.fill(name -> "<" + name + ">"));
        assertEquals("/orders/$1/lines/$1", lines.fill(_ -> "$1"));
    }

    /** Knows a variable whose expression has braces. */
    @Test
    void fillsAVariableWithBracesInItsExpression() {
        assertEquals("/years/2024/x", new Endpoint("GET", "/years/{year:\\d{4}}/x", List.of(), "", false)
                .fill(_ -> "2024"));
    }

    /** Matches one step of a path for each variable, and only with the same method. */
    @Test
    void matchesARequest() {
        assertTrue(lines.matches("GET", "/orders/7/lines/2"));
        assertFalse(lines.matches("GET", "/orders/7/lines"));
        assertFalse(lines.matches("GET", "/orders/7/lines/2/more"));
        assertFalse(lines.matches("DELETE", "/orders/7/lines/2"));
        assertTrue(new Endpoint("GET", "/a.b", List.of(), "", false).matches("GET", "/a.b"));
        assertFalse(new Endpoint("GET", "/a.b", List.of(), "", false).matches("GET", "/axb"));
    }
}
