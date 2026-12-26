package io.github.rnachoc.migra.core.workflow;

import java.util.List;
import java.util.UUID;

/**
 * A step that passed the gate and becomes a pull request.
 *
 * @param run      the run
 * @param target   name of the application
 * @param step     name of the step
 * @param attempt  the attempt that passed
 * @param base     the last step with a pull request, where this one continues, or null to start from the original
 * @param warnings the rules that a named person has to look at, or nothing
 * @author Ignacio Rodriguez Caro
 */
public record Publication(UUID run, String target, String step, int attempt, String base, List<String> warnings) {
}
