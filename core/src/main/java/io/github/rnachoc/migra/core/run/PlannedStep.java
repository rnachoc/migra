package io.github.rnachoc.migra.core.run;

import java.util.List;

/**
 * One step of the plan that the analyzer wrote.
 *
 * @param id         name of the step, such as {@code boot-2.7}
 * @param javaBefore release of the application before the step
 * @param javaAfter  release after it
 * @param dependsOn  steps that need a pull request before this one starts
 * @author Ignacio Rodriguez Caro
 */
public record PlannedStep(String id, int javaBefore, int javaAfter, List<String> dependsOn) {

    /** Copies the list. */
    public PlannedStep {
        dependsOn = List.copyOf(dependsOn);
    }
}
