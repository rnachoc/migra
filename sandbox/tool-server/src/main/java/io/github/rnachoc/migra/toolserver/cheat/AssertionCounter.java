package io.github.rnachoc.migra.toolserver.cheat;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Adds up the assertions of the methods of one class, with those of the helpers that they call.
 *
 * @author Ignacio Rodriguez Caro
 */
final class AssertionCounter {

    private final Map<String, List<MethodFacts>> methods;
    /** The counter of the class around this one, or null. */
    private final AssertionCounter outer;
    private final StepLimit limit;

    /**
     * @param outer the counter of the class around this one, whose methods it can call, or null
     * @param limit shared by all classes of a patch
     */
    AssertionCounter(ClassFacts type, AssertionCounter outer, StepLimit limit) {
        limit.spend(type.methods().size());
        this.methods = type.methodsByKey();
        this.outer = outer;
        this.limit = limit;
    }

    /** Returns the methods of the class by name and number of parameters. */
    Map<String, List<MethodFacts>> methods() {
        return methods;
    }

    /** Adds up the assertions of methods with the same key. */
    Tally of(List<MethodFacts> overloads) {
        return overloads.stream().map(method -> of(method, new HashSet<>())).reduce(Tally.NONE, Tally::plus);
    }

    /** Follows the helpers. The open methods stop a helper that calls itself. */
    private Tally of(MethodFacts method, Set<String> open) {
        limit.step();
        if (!open.add(method.key())) {
            return Tally.NONE;
        }
        Tally sum = method.tally();
        for (MethodFacts.HelperCall call : method.helperCalls()) {
            Tally inside = ofHelper(call.key(), open);
            sum = sum.plus(switch (call.mode()) {
                case ALWAYS -> inside;
                case SOMETIMES -> inside.insideCondition();
                case EXPECTED_TO_FAIL -> inside.expectedToFail();
            });
        }
        open.remove(method.key());
        return sum;
    }

    /** Looks for a helper in the class, and then in the one around it: a method of the inner class hides the others. */
    private Tally ofHelper(String key, Set<String> open) {
        List<MethodFacts> helpers = methods.get(key);
        if (helpers == null) {
            return outer == null ? Tally.NONE : outer.ofHelper(key, new HashSet<>());
        }
        return helpers.stream()
                .filter(helper -> !helper.runs())
                .map(helper -> of(helper, open))
                .reduce(Tally.NONE, Tally::plus);
    }
}
