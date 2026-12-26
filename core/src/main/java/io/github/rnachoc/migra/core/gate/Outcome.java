package io.github.rnachoc.migra.core.gate;

/**
 * The five answers of the gate (ADR 0002). Every decision is exactly one of them.
 *
 * @author Ignacio Rodriguez Caro
 */
public enum Outcome {
    /** Every rule holds. */
    OPEN_PR,
    /** Every blocking rule holds, and a named person has to look at a warning. */
    OPEN_PR_FLAGGED,
    /** A rule is broken and the step has attempts left. */
    RETRY,
    /** A person has to decide. */
    ESCALATE,
    /** A hard rule is broken. The step stops. */
    ABORT_STEP;

    /** Says if the step ends with a pull request, so that the steps after it can start. */
    public boolean opensPullRequest() {
        return this == OPEN_PR || this == OPEN_PR_FLAGGED;
    }
}
