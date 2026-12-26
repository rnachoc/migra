package io.github.rnachoc.migra.verifier.compare;

import io.github.rnachoc.migra.verifier.VerifierException;
import java.util.List;
import java.util.function.UnaryOperator;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Places in a JSON document: the names of the fields with slashes between them. {@code *} is any field or any element of
 * a list, and {@code **} is any number of levels.
 *
 * @author Ignacio Rodriguez Caro
 */
record JsonPlace(List<String> steps) {

    /** Reads a place such as {@code /page/created}. A slash alone is the whole document. */
    static JsonPlace of(String text) {
        if (!text.startsWith("/")) {
            throw new VerifierException("a place in JSON starts with a slash: " + text);
        }
        return new JsonPlace("/".equals(text) ? List.of() : List.of(text.substring(1).split("/", -1)));
    }

    /** Returns a document with a change in every place that matches. The one it gets stays the same. */
    JsonNode change(JsonNode document, UnaryOperator<JsonNode> change) {
        return change(document, steps, change);
    }

    /** Changes the places below one node. */
    private static JsonNode change(JsonNode node, List<String> steps, UnaryOperator<JsonNode> change) {
        if (steps.isEmpty()) {
            return change.apply(node);
        }
        String step = steps.getFirst();
        List<String> rest = steps.subList(1, steps.size());
        JsonNode start = "**".equals(step) ? change(node, rest, change) : node;
        List<String> below = "**".equals(step) ? steps : rest;
        if (start instanceof ObjectNode object) {
            ObjectNode copy = object.objectNode();
            object.forEachEntry((name, value) -> copy.set(name,
                    matches(step, name) ? change(value, below, change) : value));
            return copy;
        }
        if (start instanceof ArrayNode array) {
            ArrayNode copy = array.arrayNode();
            for (int i = 0; i < array.size(); i++) {
                copy.add(matches(step, String.valueOf(i)) ? change(array.get(i), below, change) : array.get(i));
            }
            return copy;
        }
        return start;
    }

    /** Says whether a step goes through a field or an element. */
    private static boolean matches(String step, String name) {
        return "*".equals(step) || "**".equals(step) || step.equals(name);
    }
}
