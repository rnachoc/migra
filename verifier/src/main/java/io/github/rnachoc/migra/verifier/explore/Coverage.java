package io.github.rnachoc.migra.verifier.explore;

import io.github.rnachoc.migra.verifier.endpoint.Endpoint;
import io.github.rnachoc.migra.verifier.traffic.Exchange;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.SortedMap;
import java.util.TreeMap;

/**
 * Which operations a scenario uses. An operation without a success is a gap that a person has to fill.
 *
 * @param covered operations with at least one success
 * @param total   operations of the application
 * @author Ignacio Rodriguez Caro
 */
public record Coverage(int covered, int total, List<Operation> operations) {

    /**
     * One operation.
     *
     * @param statuses number of answers by status code
     * @author Ignacio Rodriguez Caro
     */
    public record Operation(String method, String path, boolean covered, SortedMap<Integer, Integer> statuses) {
    }

    /** Counts the answers of each operation. */
    public static Coverage of(List<Endpoint> endpoints, List<Exchange> exchanges) {
        List<Operation> operations = new ArrayList<>();
        // A path without variables wins, as in Spring: /orders/search is not an item of /orders/{id}.
        List<Endpoint> byPrecision = endpoints.stream().sorted(Comparator.comparing(Endpoint::hasVariables)).toList();
        for (Endpoint endpoint : endpoints) {
            SortedMap<Integer, Integer> statuses = new TreeMap<>();
            for (Exchange exchange : exchanges) {
                String path = exchange.request().path().replaceFirst("\\?.*", "");
                if (byPrecision.stream().filter(it -> it.matches(exchange.request().method(), path)).findFirst()
                        .filter(endpoint::equals).isPresent()) {
                    statuses.merge(exchange.answer().status(), 1, Integer::sum);
                }
            }
            operations.add(new Operation(endpoint.method(), endpoint.path(),
                    statuses.keySet().stream().anyMatch(status -> status >= 200 && status < 300), statuses));
        }
        return new Coverage((int) operations.stream().filter(Operation::covered).count(), operations.size(), operations);
    }
}
