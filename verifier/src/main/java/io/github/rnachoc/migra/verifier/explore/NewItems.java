package io.github.rnachoc.migra.verifier.explore;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.MatchResult;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Makes the body of a request that creates something from an item that exists.
 *
 * @author Ignacio Rodriguez Caro
 */
final class NewItems {

    private static final Pattern DIGITS = Pattern.compile("\\d+");
    private static final Pattern ISO_DATE = Pattern.compile("\\d{4}-\\d{2}-\\d{2}.*");

    /** Not meant to be created. */
    private NewItems() {
    }

    /** Returns a copy of an item without its id, which the application gives. */
    static ObjectNode copy(ObjectNode item) {
        ObjectNode copy = item.deepCopy();
        copy.remove("id");
        return copy;
    }

    /**
     * Returns a copy whose identifying texts are new. A text field identifies an item when no two items share its value,
     * such as a code or an email. Dates stay as they are.
     *
     * @param round makes the result different each time
     */
    static ObjectNode fresh(List<ObjectNode> items, int round) {
        ObjectNode copy = copy(items.getLast());
        for (String field : List.copyOf(copy.propertyNames())) {
            JsonNode value = copy.get(field);
            if (value.isString() && !ISO_DATE.matcher(value.asString()).matches() && isUnique(items, field)) {
                copy.put(field, change(value.asString(), round));
            }
        }
        return copy;
    }

    /** Says whether every item has a different value in a field. */
    private static boolean isUnique(List<ObjectNode> items, String field) {
        Set<String> seen = new HashSet<>();
        return items.size() > 1 && items.stream().allMatch(item -> seen.add(item.path(field).asString("")));
    }

    /** Changes the last number of a text and keeps its length, or adds a letter when it has none. */
    private static String change(String text, int round) {
        Matcher digits = DIGITS.matcher(text);
        MatchResult last = digits.results().reduce((_, next) -> next).orElse(null);
        if (last == null) {
            return text + (char) ('a' + round % 26);
        }
        String nines = "9".repeat(last.group().length());
        String number = String.valueOf(Long.parseLong(nines.substring(0, Math.min(nines.length(), 9))) - round);
        String padded = "0".repeat(Math.max(0, last.group().length() - number.length())) + number;
        return text.substring(0, last.start()) + padded + text.substring(last.end());
    }
}
