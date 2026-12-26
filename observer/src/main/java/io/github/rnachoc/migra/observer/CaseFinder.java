package io.github.rnachoc.migra.observer;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.LongFunction;

/**
 * Looks for the calls to one method that show different behavior. It starts with typical arguments. Then it changes one
 * value at a time and searches for the limit where the outcome changes.
 *
 * @author Ignacio Rodriguez Caro
 */
final class CaseFinder {

    private static final String THROWS = "throws ";
    /** With typical arguments this means that the object lacks something, and not that the application does it. */
    private static final String INCOMPLETE = "throws NullPointerException";
    private static final int MAX_REPAIRS = 6;
    private static final int LONGEST_TEXT = 400;
    private static final long LARGEST_NUMBER = 1_000_000;
    /** Texts of a common form, for a method that refuses the name of a property as its value. */
    private static final List<String> TEXTS = Arrays.asList("2024-09-15", "a@b.es", "A1", "1", "ES");
    /** Texts that code often treats in another way. */
    private static final List<String> SPECIAL_TEXTS = Arrays.asList("", " ", "a;b,\"c\"\nd", "\u00e1\u00f1");

    private final Runner runner;
    /** The calls to keep, with their outcomes. */
    private final Map<Call, String> cases = new LinkedHashMap<Call, String>();
    private final Set<String> outcomes = new HashSet<String>();

    /** Creates a finder for one method. */
    CaseFinder(Runner runner) {
        this.runner = runner;
    }

    /**
     * Returns the calls worth a test with their outcomes. There are none if the typical call cannot be repeated or if the
     * object lacks something that only the running application gives it, such as a connection.
     */
    Map<Call, String> find(Call typical) {
        Call base = repair(runner.outcome(typical) == null ? withoutFlags(typical) : typical);
        String outcome = runner.outcome(base);
        if (outcome == null || outcome.startsWith(INCOMPLETE)) {
            return cases;
        }
        keep(base, outcome);
        String failure = failure(outcome);
        together(base, failure, null);
        for (String text : SPECIAL_TEXTS) {
            together(base, failure, text);
        }
        together(base, failure, false);
        for (int i = 0; i < base.arguments().size(); i++) {
            for (Map.Entry<String, Class<?>> slot : base.arguments().get(i).slots().entrySet()) {
                limits(base, failure, i, slot.getKey(), slot.getValue());
            }
        }
        return cases;
    }

    /** Keeps a call, unless another one already shows the same. */
    private void keep(Call call, String outcome) {
        if (outcome != null && outcomes.add(outcome)) {
            cases.put(call, outcome);
        }
    }

    /** Returns the text of an exception, or an empty text for any other outcome. */
    private static String failure(String outcome) {
        return outcome != null && outcome.startsWith(THROWS) ? outcome : "";
    }

    /** Returns the call with {@code false} in every place for a boolean, for a method that only does harm with a flag. */
    private static Call withoutFlags(Call typical) {
        Call changed = typical;
        for (int i = 0; i < typical.arguments().size(); i++) {
            for (Map.Entry<String, Class<?>> slot : typical.arguments().get(i).slots().entrySet()) {
                if (fits(slot.getValue(), false)) {
                    changed = changed.with(i, slot.getKey(), false);
                }
            }
        }
        return changed;
    }

    /** Changes values until a method that refuses the typical arguments accepts them. Returns the first call if none does. */
    private Call repair(Call typical) {
        Call current = typical;
        Set<String> seen = new HashSet<String>();
        seen.add(failure(runner.outcome(current)));
        for (int round = 0; round < MAX_REPAIRS && !seen.contains(""); round++) {
            Call better = next(current, seen);
            if (better == null) {
                return typical;
            }
            current = better;
        }
        return seen.contains("") ? current : typical;
    }

    /** Returns a call that fails in a new way or does not fail, and remembers how it fails. */
    private Call next(Call current, Set<String> seen) {
        Call progress = null;
        String progressFailure = null;
        for (int i = 0; i < current.arguments().size(); i++) {
            for (Map.Entry<String, Class<?>> slot : current.arguments().get(i).slots().entrySet()) {
                if (slot.getValue() != String.class) {
                    continue;
                }
                for (String text : TEXTS) {
                    Call candidate = current.with(i, slot.getKey(), text);
                    String outcome = runner.outcome(candidate);
                    if (outcome != null && failure(outcome).isEmpty()) {
                        seen.add("");
                        return candidate;
                    }
                    if (outcome != null && progress == null && !seen.contains(outcome)) {
                        progress = candidate;
                        progressFailure = outcome;
                    }
                }
            }
        }
        seen.add(String.valueOf(progressFailure));
        return progress;
    }

    /**
     * Puts one value in every place where it fits. The places that make the call fail in another way get a case each. All
     * the others share one case, so that a test stays short.
     */
    private void together(Call base, String failure, Object value) {
        Call all = base;
        for (int i = 0; i < base.arguments().size(); i++) {
            for (Map.Entry<String, Class<?>> slot : base.arguments().get(i).slots().entrySet()) {
                if (!fits(slot.getValue(), value)) {
                    continue;
                }
                Call one = base.with(i, slot.getKey(), value);
                String outcome = runner.outcome(one);
                if (outcome == null) {
                    continue;
                }
                if (failure(outcome).equals(failure)) {
                    all = all.with(i, slot.getKey(), value);
                } else {
                    keep(one, outcome);
                }
            }
        }
        if (all != base) {
            keep(all, runner.outcome(all));
        }
    }

    /** Says whether a value can go in a place of a type. */
    private static boolean fits(Class<?> type, Object value) {
        return value == null ? !type.isPrimitive() : type == value.getClass()
                || (type == boolean.class && value instanceof Boolean);
    }

    /** Searches for the length of a text or the number where the method starts to fail in another way. */
    private void limits(Call base, String failure, int index, String slot, Class<?> type) {
        if (type == String.class) {
            limit(base, failure, 1, LONGEST_TEXT, length -> base.with(index, slot, Observed.letters((int) length)));
        } else if (Argument.isNumber(type)) {
            limit(base, failure, 1, LARGEST_NUMBER, number -> base.with(index, slot, number(type, number)));
            limit(base, failure, 1, -LARGEST_NUMBER, number -> base.with(index, slot, number(type, number)));
        }
    }

    /** Keeps the last call that behaves as the typical one and the first that does not. */
    private void limit(Call base, String failure, long start, long end, LongFunction<Call> change) {
        long same = start;
        long other = end;
        if (!sameAs(failure, change.apply(same)) || sameAs(failure, change.apply(other))) {
            return;
        }
        while (Math.abs(other - same) > 1) {
            long middle = same + (other - same) / 2;
            if (sameAs(failure, change.apply(middle))) {
                same = middle;
            } else {
                other = middle;
            }
        }
        for (long side : new long[] {same, other}) {
            Call call = change.apply(side);
            String outcome = runner.outcome(call);
            if (outcome != null) {
                // Kept also when the outcome is known, because the limit itself is the behavior.
                outcomes.add(outcome);
                cases.put(call, outcome);
            }
        }
    }

    /** Says whether a call fails in the same way as the typical one, or does not fail either. */
    private boolean sameAs(String failure, Call call) {
        String outcome = runner.outcome(call);
        return outcome != null && failure(outcome).equals(failure);
    }

    /** Turns a number into the wanted type. */
    private static Object number(Class<?> type, long value) {
        if (type == BigDecimal.class) {
            return BigDecimal.valueOf(value);
        }
        return type == BigInteger.class ? BigInteger.valueOf(value) : Observed.number(type, value);
    }
}
