package io.github.rnachoc.migra.core.workflow;

import io.github.rnachoc.migra.core.gate.Facts;
import io.temporal.activity.ActivityInterface;

/**
 * The work on the code: recipes, builds and checks. It happens in sandboxes, far from this service.
 *
 * @author Ignacio Rodriguez Caro
 */
@ActivityInterface(namePrefix = "tools-")
public interface StepTools {

    /** Does one attempt of a step and returns what was measured. */
    Facts run(StepAttempt attempt);

    /** Opens the pull request of a step that passed the gate, and returns its number. */
    long publish(Publication publication);
}
