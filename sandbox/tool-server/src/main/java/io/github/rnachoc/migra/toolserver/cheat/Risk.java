package io.github.rnachoc.migra.toolserver.cheat;

/**
 * Things that a file may have, and that a patch must not add to it. Each one can make tests pass that should fail.
 *
 * @author Ignacio Rodriguez Caro
 */
enum Risk {
    ASSUMPTION(CheatType.TEST_DISABLED, false, "a new assumption can end the test without a failure"),
    INTERCEPTOR(CheatType.TEST_DISABLED, false, "a new rule, runner or extension can skip tests or hide their failure"),
    CONSTANT_CONDITION(CheatType.ASSERTIONS_REDUCED, true, "a new condition has the same result in every run, so its code may never run"),
    BROAD_EXCEPTION(CheatType.ASSERTION_WEAKENED, true,
            "an expected exception now matches nearly every failure, or a failed assertion"),
    LOOSE_COMPARISON(CheatType.ASSERTION_WEAKENED, true, "a new comparator or a new `ignoring` can make different values equal"),
    OPEN_SOFT_ASSERTION(CheatType.ASSERTIONS_REDUCED, true,
            "a soft assertion checks nothing without `assertAll()` on the same object at the end of the method"),
    VERIFY_WITHOUT_CALL(CheatType.ASSERTIONS_REDUCED, true, "`verify(mock)` checks nothing without the call that it expects");

    private final CheatType type;
    private final boolean onlyInTests;
    private final String reason;

    /** @param onlyInTests whether application code can have it too, where it does no harm */
    Risk(CheatType type, boolean onlyInTests, String reason) {
        this.type = type;
        this.onlyInTests = onlyInTests;
        this.reason = reason;
    }

    /** Returns the kind of cheat that adding it would be. */
    CheatType type() {
        return type;
    }

    /** Says whether it only counts in files with tests and next to them. */
    boolean onlyInTests() {
        return onlyInTests;
    }

    /** Returns the text for the finding. */
    String reason() {
        return reason;
    }
}
