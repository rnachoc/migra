package io.github.rnachoc.migra.toolserver.cheat;

import io.github.rnachoc.migra.toolserver.Refusal;

/**
 * Stops the work on code where each part uses the one before many times, which would take forever to follow.
 *
 * @author Ignacio Rodriguez Caro
 */
final class StepLimit {

    private int left;

    /** Creates a limit with this number of steps left. */
    StepLimit(int steps) {
        this.left = steps;
    }

    /** Uses one step. */
    void step() {
        spend(1);
    }

    /** Uses several steps. Refuses the patch when none is left. */
    void spend(int steps) {
        left -= steps;
        if (left < 0) {
            throw new Refusal("the files of this patch have names that refer to each other too often to check",
                    "Write the values and the assertions in a more direct way, or send fewer files.");
        }
    }
}
