package io.github.rnachoc.migra.verifier.explore;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * Tests the content for new items.
 *
 * @author Ignacio Rodriguez Caro
 */
class NewItemsTest {

    /** Reads an object. */
    private static ObjectNode item(String json) {
        return (ObjectNode) JsonMapper.shared().readTree(json);
    }

    private final List<ObjectNode> items = List.of(
            item("{\"id\":1,\"code\":\"A-0001\",\"name\":\"Ana\",\"since\":\"2024-01-01\",\"kind\":\"x\",\"total\":5}"),
            item("{\"id\":2,\"code\":\"A-0002\",\"name\":\"Eva\",\"since\":\"2024-01-02\",\"kind\":\"x\",\"total\":6}"));

    /** Changes only the texts that identify an item, and keeps their form. */
    @Test
    void changesWhatIdentifiesAnItem() {
        assertEquals(item("{\"code\":\"A-9999\",\"name\":\"Evaa\",\"since\":\"2024-01-02\",\"kind\":\"x\",\"total\":6}"),
                NewItems.fresh(items, 0));
        assertEquals(item("{\"code\":\"A-9997\",\"name\":\"Evac\",\"since\":\"2024-01-02\",\"kind\":\"x\",\"total\":6}"),
                NewItems.fresh(items, 2));
    }

    /** Cannot know what identifies an item when there is only one. */
    @Test
    void changesNothingWithOneItem() {
        assertEquals(NewItems.copy(items.getFirst()), NewItems.fresh(items.subList(0, 1), 0));
    }

    /** Works with a number that is longer than any number type. */
    @Test
    void changesALongNumber() {
        List<ObjectNode> accounts = List.of(item("{\"n\":\"00000000000000000000001\"}"),
                item("{\"n\":\"00000000000000000000002\"}"));

        assertEquals(item("{\"n\":\"00000000000000999999998\"}"), NewItems.fresh(accounts, 1));
    }

    /** Leaves the item as it was. */
    @Test
    void doesNotChangeTheItem() {
        NewItems.fresh(items, 0);

        assertEquals("A-0002", items.getLast().get("code").asString());
    }
}
