package io.github.rnachoc.migra.core.run;

import java.util.List;

/**
 * A run with its steps, as the API returns it.
 *
 * @param run   the run
 * @param steps its steps in the order of the plan
 * @author Ignacio Rodriguez Caro
 */
public record RunDetails(Run run, List<RunStep> steps) {
}
