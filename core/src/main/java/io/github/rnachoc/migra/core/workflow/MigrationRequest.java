package io.github.rnachoc.migra.core.workflow;

import io.github.rnachoc.migra.core.run.PlannedStep;
import java.util.List;
import java.util.UUID;

/**
 * The input of a migration. It is complete, so a workflow never reads a plan that changed in the meantime.
 *
 * @param run      identity of the run
 * @param target   name of the application
 * @param steps    the plan, in an order in which each step comes after those that it depends on
 * @param attempts how many times a step may be tried
 * @author Ignacio Rodriguez Caro
 */
public record MigrationRequest(UUID run, String target, List<PlannedStep> steps, int attempts) {
}
