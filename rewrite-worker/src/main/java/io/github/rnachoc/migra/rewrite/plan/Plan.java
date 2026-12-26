package io.github.rnachoc.migra.rewrite.plan;

import io.github.rnachoc.migra.rewrite.finding.SeenBy;
import java.util.List;
import java.util.Map;

/**
 * The migration of one application: the steps it needs, in an order that works, and why it does not need the others.
 *
 * @param schema version of this format
 * @author Ignacio Rodriguez Caro
 */
public record Plan(int schema, List<PlannedStep> steps, List<NotNeeded> notNeeded) {

    /**
     * A step of the plan. Each one ends in one decision of the gate and at most one pull request.
     *
     * @param order      position, from 1
     * @param reason     why the application needs it
     * @param javaBefore Java release of the application before the step
     * @param javaAfter  Java release after it
     * @param modules    modules it is expected to change
     * @param recipes    OpenRewrite recipes that run first. Empty when only the agent works on it.
     * @param findings   number of findings it has to handle, by who notices them
     */
    public record PlannedStep(int order, Step id, String title, String reason, int javaBefore, int javaAfter,
                              List<String> modules, List<String> recipes, Map<SeenBy, Long> findings,
                              List<DependsOn> dependsOn) {
    }

    /** A step that has to be merged before, and why. */
    public record DependsOn(Step step, String reason) {
    }

    /** A step that the application does not need, and why. */
    public record NotNeeded(Step id, String reason) {
    }
}
