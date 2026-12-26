package io.github.rnachoc.migra.core.run;

import io.github.rnachoc.migra.core.gate.Outcome;

/**
 * Where a step is.
 *
 * @author Ignacio Rodriguez Caro
 */
public enum StepStatus {
    /** It has not started. */
    WAITING,
    /** Its last attempt did not pass, and there will be another one. */
    RETRYING,
    /** It is ready for a pull request. */
    READY,
    /** It is ready for a pull request that a named person has to review. */
    READY_FLAGGED,
    /** A person has to decide. */
    ESCALATED,
    /** It stopped at a hard rule. */
    ABORTED,
    /** A step that it depends on is not ready, so it never started. */
    BLOCKED;

    /** Returns the status after a decision of the gate. */
    static StepStatus after(Outcome outcome) {
        return switch (outcome) {
            case OPEN_PR -> READY;
            case OPEN_PR_FLAGGED -> READY_FLAGGED;
            case RETRY -> RETRYING;
            case ESCALATE -> ESCALATED;
            case ABORT_STEP -> ABORTED;
        };
    }
}
