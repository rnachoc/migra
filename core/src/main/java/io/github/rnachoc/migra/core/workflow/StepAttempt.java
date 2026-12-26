package io.github.rnachoc.migra.core.workflow;

import java.util.UUID;

/**
 * What the tools need to know to work on a step.
 *
 * @param run        the run
 * @param target     name of the application
 * @param step       name of the step
 * @param attempt    number of the attempt, from 1
 * @param base       the last step that is ready, whose code this one continues, or null to start from the original
 * @param javaBefore release of the application before the step
 * @param javaAfter  release after it
 * @author Ignacio Rodriguez Caro
 */
public record StepAttempt(UUID run, String target, String step, int attempt, String base, int javaBefore,
        int javaAfter) {
}
