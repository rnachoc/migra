package io.github.rnachoc.migra.core.gate;

import java.util.Map;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.regex.Pattern;

/**
 * What the deterministic tools measured on one attempt of a step. Every fact is a number with a name, such as
 * {@code tests.failed}. There is no text in it, so nothing that an application or a model wrote reaches the gate.
 *
 * @param values the numbers by name
 * @author Ignacio Rodriguez Caro
 */
public record Facts(SortedMap<String, Long> values) {

    private static final Pattern NAME = Pattern.compile("[a-z][a-z0-9_]*(\\.[a-z][a-z0-9_]*)+");

    /** Copies the numbers and checks their names. */
    public Facts {
        values.keySet().forEach(Facts::requireName);
        values = new TreeMap<>(values);
    }

    /** Creates facts from any map. */
    public static Facts of(Map<String, Long> values) {
        return new Facts(new TreeMap<>(values));
    }

    /** Returns facts for a step whose tools did not answer. */
    public static Facts none() {
        return of(Map.of());
    }

    /** Returns a fact, or null if nobody measured it. */
    public Long value(String name) {
        return values.get(name);
    }

    /** Fails if a text cannot be the name of a fact. */
    static String requireName(String name) {
        if (!NAME.matcher(name).matches()) {
            throw new IllegalArgumentException("not the name of a fact");
        }
        return name;
    }
}
