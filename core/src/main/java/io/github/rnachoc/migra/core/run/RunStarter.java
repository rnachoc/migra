package io.github.rnachoc.migra.core.run;

import java.util.List;
import java.util.UUID;

/**
 * Starts the workflow of a run. The implementation belongs to the package of the workflow, so that this package does
 * not know Temporal.
 *
 * @author Ignacio Rodriguez Caro
 */
public interface RunStarter {

    /** Starts it and returns at once. It throws an exception if the engine does not answer. */
    void start(UUID run, String target, List<PlannedStep> steps);
}
