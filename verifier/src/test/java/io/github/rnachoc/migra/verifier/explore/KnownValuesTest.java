package io.github.rnachoc.migra.verifier.explore;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Tests which values of the answers are used in the next requests.
 *
 * @author Ignacio Rodriguez Caro
 */
class KnownValuesTest {

    private final KnownValues known = new KnownValues();

    /** Learns from a JSON answer. */
    private void learn(String path, String json) {
        known.learn(path, json.getBytes(StandardCharsets.UTF_8));
    }

    /** Takes the id of an order from the list of orders, and not from another list. */
    @Test
    void prefersTheNearestCollection() {
        learn("/customers", "[{\"id\":1},{\"id\":2}]");
        learn("/orders", "[{\"id\":7,\"note\":null},{\"id\":8},{\"id\":8}]");

        assertEquals(List.of("7", "8"), known.valuesOf("/orders/{id}", "id"));
        assertEquals(List.of("1", "2"), known.valuesOf("/customers/{id}/lines", "id"));
    }

    /** Uses a value from any place when no collection is near. */
    @Test
    void usesOtherAnswers() {
        learn("/orders", "{\"page\":1,\"items\":[{\"id\":7,\"customer\":{\"sku\":\"A-1\"}}]}");

        assertEquals(List.of("A-1"), known.valuesOf("/prices", "sku"));
        assertEquals(List.of(), known.valuesOf("/prices", "color"));
    }

    /** Finds the list inside an object with other fields. */
    @Test
    void findsTheListOfAPage() {
        learn("/orders", "{\"page\":1,\"items\":[{\"id\":7}]}");

        assertEquals(1, known.itemsFor("/orders").size());
    }

    /** Does not mix paths that start with the same letters. */
    @Test
    void doesNotMixPathsWithTheSameStart() {
        learn("/orders", "[{\"id\":7}]");

        assertEquals(List.of(), known.itemsFor("/orders-old"));
    }

    /** Leaves out an answer that is not JSON. */
    @Test
    void ignoresOtherAnswers() {
        learn("/export", "a;b\n1;2\n");
        learn("/empty", "");

        assertEquals(List.of(), known.itemsFor("/export"));
        assertEquals(List.of(), known.itemsFor("/empty"));
    }
}
