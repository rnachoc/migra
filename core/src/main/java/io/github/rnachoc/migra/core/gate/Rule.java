package io.github.rnachoc.migra.core.gate;

import java.util.Optional;

/**
 * One line of {@code gate-rules.yaml}: a fact, its limit and what follows when the limit is broken.
 *
 * @param id        name of the rule
 * @param fact      the fact that it looks at
 * @param bound     on which side of the limit the fact has to be
 * @param limit     the limit
 * @param otherwise what a broken rule leads to
 * @param hint      what to do about it, for the agent and for a person
 * @author Ignacio Rodriguez Caro
 */
public record Rule(String id, String fact, Bound bound, Limit limit, Severity otherwise, String hint) {

    /** The side of the limit that is allowed. */
    public enum Bound { AT_MOST, AT_LEAST }

    /**
     * A limit: a fixed number or another fact of the same attempt.
     *
     * @param number the number, or null
     * @param fact   the name of the fact, or null
     */
    public record Limit(Long number, String fact) {

        /** Checks that there is one of the two. */
        public Limit {
            if ((number == null) == (fact == null)) {
                throw new IllegalArgumentException("a limit is a number or a fact");
            }
            if (fact != null) {
                Facts.requireName(fact);
            }
        }

        /** Returns the number for these facts, or null if nobody measured it. */
        Long in(Facts facts) {
            return number != null ? number : facts.value(fact);
        }
    }

    /** Checks the name of the fact. */
    public Rule {
        Facts.requireName(fact);
    }

    /** Looks at the facts. Returns nothing if the rule holds. */
    Optional<Finding> check(Facts facts) {
        Long actual = facts.value(fact);
        Long allowed = limit.in(facts);
        if (actual == null || allowed == null) {
            return Optional.of(new Finding(id, otherwise, false, actual, allowed, hint));
        }
        boolean holds = bound == Bound.AT_MOST ? actual <= allowed : actual >= allowed;
        return holds ? Optional.empty() : Optional.of(new Finding(id, otherwise, true, actual, allowed, hint));
    }
}
