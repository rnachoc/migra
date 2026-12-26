package io.github.rnachoc.migra.toolserver.cheat;

/**
 * What the assertions of a method add up to.
 *
 * @param total assertions that can fail. `assertTrue(true)` is not one.
 * @param strong the ones that compare a value, so not `assertNotNull` and the like
 * @param unconditional the ones outside branches, loops, catch blocks and lambdas that may never run
 * @param expectsTrue assertions that a condition holds
 * @param expectsFalse assertions that a condition does not hold
 * @param inverted assertions inside `assertThrows` and the like, where the test needs them to fail. Not in the others.
 * @author Ignacio Rodriguez Caro
 */
record Tally(int total, int strong, int unconditional, int expectsTrue, int expectsFalse, int inverted) {

    static final Tally NONE = new Tally(0, 0, 0, 0, 0, 0);

    /** Returns the tally of a single assertion. */
    static Tally one(boolean strong, boolean unconditional) {
        return new Tally(1, strong ? 1 : 0, unconditional ? 1 : 0, 0, 0, 0);
    }

    /** Returns the sum of both. */
    Tally plus(Tally other) {
        return new Tally(
                total + other.total,
                strong + other.strong,
                unconditional + other.unconditional,
                expectsTrue + other.expectsTrue,
                expectsFalse + other.expectsFalse,
                inverted + other.inverted);
    }

    /** Returns the same assertions in a place that may not run. */
    Tally insideCondition() {
        return new Tally(total, strong, 0, expectsTrue, expectsFalse, inverted);
    }

    /** Returns the same assertions in a place where the test needs a failure. */
    Tally expectedToFail() {
        return new Tally(0, 0, 0, 0, 0, total + inverted);
    }
}
