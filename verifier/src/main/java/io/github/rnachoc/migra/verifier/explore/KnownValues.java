package io.github.rnachoc.migra.verifier.explore;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * Values that the application has already shown in its answers. A request for one order needs the id of an order that
 * exists, and the list of orders has it.
 *
 * @author Ignacio Rodriguez Caro
 */
final class KnownValues {

    private static final int MAX_VALUES = 100;
    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final Map<String, List<ObjectNode>> collections = new LinkedHashMap<>();
    private final Map<String, Set<String>> byField = new LinkedHashMap<>();

    /** Keeps the values of an answer to a path. An answer that is not JSON has none. */
    void learn(String path, byte[] body) {
        JsonNode root;
        try {
            root = JSON.readTree(body);
        } catch (JacksonException _) {
            return;
        }
        List<ObjectNode> items = items(root);
        if (!items.isEmpty()) {
            collections.putIfAbsent(path, items);
        }
        collect(root);
    }

    /** Returns the objects of an answer that is a list, or that has a list in one of its fields. */
    private static List<ObjectNode> items(JsonNode root) {
        JsonNode list = root.isArray() ? root
                : root.valueStream().filter(JsonNode::isArray).findFirst().orElse(root);
        List<ObjectNode> items = new ArrayList<>();
        if (list.isArray()) {
            list.forEach(item -> {
                if (item instanceof ObjectNode object) {
                    items.add(object);
                }
            });
        }
        return items;
    }

    /** Adds every field with a simple value, at any depth. */
    private void collect(JsonNode node) {
        node.forEachEntry((name, value) -> {
            if (value.isValueNode() && !value.isNull()) {
                Set<String> values = byField.computeIfAbsent(name, _ -> new LinkedHashSet<>());
                if (values.size() < MAX_VALUES) {
                    values.add(value.asString());
                }
            }
        });
        node.forEach(this::collect);
    }

    /** Returns the objects of the collection with the longest path that a path starts with. */
    List<ObjectNode> itemsFor(String path) {
        return collectionOf(path).map(collections::get).orElse(List.of());
    }

    /** Returns the values of a field: those of the nearest collection, or else those of any answer. */
    List<String> valuesOf(String path, String field) {
        List<String> near = itemsFor(path).stream().map(item -> item.path(field))
                .filter(value -> value.isValueNode() && !value.isNull()).map(JsonNode::asString).distinct().toList();
        return near.isEmpty() ? List.copyOf(byField.getOrDefault(field, Set.of())) : near;
    }

    /** Returns the path of the nearest collection. */
    private Optional<String> collectionOf(String path) {
        return collections.keySet().stream().filter(known -> path.equals(known) || path.startsWith(known + "/"))
                .max(Comparator.comparingInt(String::length));
    }
}
