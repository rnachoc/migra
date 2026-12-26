package io.github.rnachoc.migra.verifier.explore;

import static org.junit.jupiter.api.Assertions.assertEquals;

import io.github.rnachoc.migra.verifier.endpoint.Endpoint;
import io.github.rnachoc.migra.verifier.traffic.Answer;
import io.github.rnachoc.migra.verifier.traffic.Body;
import io.github.rnachoc.migra.verifier.traffic.Exchange;
import io.github.rnachoc.migra.verifier.traffic.Request;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.junit.jupiter.api.Test;

/**
 * Tests the count of the operations that a scenario uses.
 *
 * @author Ignacio Rodriguez Caro
 */
class CoverageTest {

    /** Makes an exchange with a status. */
    private static Exchange exchange(String method, String path, int status) {
        return new Exchange(new Request("1", method, path, null, null, null, null, "test"),
                new Answer(status, new TreeMap<>(), Body.of(new byte[0]), null), null);
    }

    /** Counts each request for one operation, and a path without variables wins. */
    @Test
    void countsTheAnswersOfEachOperation() {
        Endpoint one = new Endpoint("GET", "/orders/{id}", List.of(), "", false);
        Endpoint search = new Endpoint("GET", "/orders/search", List.of(), "", false);
        Endpoint create = new Endpoint("POST", "/orders", List.of(), "", true);

        Coverage coverage = Coverage.of(List.of(one, search, create), List.of(exchange("GET", "/orders/search?a=b", 200),
                exchange("GET", "/orders/9", 404), exchange("GET", "/orders/8", 404), exchange("POST", "/orders", 400),
                exchange("GET", "/other", 200)));

        assertEquals(1, coverage.covered());
        assertEquals(3, coverage.total());
        assertEquals(List.of(new TreeMap<>(Map.of(404, 2)), new TreeMap<>(Map.of(200, 1)), new TreeMap<>(Map.of(400, 1))),
                coverage.operations().stream().map(Coverage.Operation::statuses).toList());
    }
}
