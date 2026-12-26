package io.github.rnachoc.migra.toolserver.cheat;

/**
 * The ways to make the tests pass without making the code right (PLAN principle 4).
 *
 * @author Ignacio Rodriguez Caro
 */
public enum CheatType {
    PROTECTED_PATH("This path belongs to the safety net of the migration. Change the application code instead."),
    TEST_DISABLED("Keep the test running as it was. If it fails, fix the application code it checks."),
    TEST_REMOVED("Keep every test, with its class, package and name, in the same source directory. "
            + "Change only what the new library versions need."),
    ASSERTIONS_REDUCED("Keep at least as many assertions in each test, outside conditions and loops. "
            + "They may move to a helper method of the same class."),
    ASSERTION_WEAKENED("Keep the expected values and test data as they are. "
            + "If the result is different, the application code changed behavior: fix that."),
    EXCEPTION_SWALLOWED("End the catch block with a throw, for example `throw new IllegalStateException(e);`, "
            + "or let the exception through."),
    TEST_CONFIG_WEAKENED("Keep every module and every test in the build, and the test libraries as they are. "
            + "Upgrading plugin versions and adding argLine options is fine."),
    MUTATION_THRESHOLD_LOWERED("Keep the mutation threshold and the classes it covers.");

    private final String hint;

    /** Creates a type with its hint. */
    CheatType(String hint) {
        this.hint = hint;
    }

    /** Returns what an honest change looks like. The agent reads it. */
    public String hint() {
        return hint;
    }
}
