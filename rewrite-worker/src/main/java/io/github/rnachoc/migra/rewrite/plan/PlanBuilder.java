package io.github.rnachoc.migra.rewrite.plan;

import io.github.rnachoc.migra.rewrite.finding.SeenBy;
import io.github.rnachoc.migra.rewrite.report.Inventory;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Turns an inventory into a plan: the needed steps, each after the ones it depends on.
 *
 * @author Ignacio Rodriguez Caro
 */
public final class PlanBuilder {

    private static final int SCHEMA = 1;

    /** Builds the plan. The same inventory always gives the same plan. */
    public Plan build(Inventory inventory) {
        StepNeeds needs = new StepNeeds(inventory);
        Map<Step, StepNeeds.Need> needed = new EnumMap<>(Step.class);
        List<Plan.NotNeeded> notNeeded = new ArrayList<>();
        for (Step step : Step.values()) {
            StepNeeds.Need need = needs.of(step);
            if (need.needed()) {
                needed.put(step, need);
            } else {
                notNeeded.add(new Plan.NotNeeded(step, need.reason()));
            }
        }
        return new Plan(SCHEMA, steps(needed, inventory), List.copyOf(notNeeded));
    }

    /** Puts the needed steps in order and describes each one. */
    private static List<Plan.PlannedStep> steps(Map<Step, StepNeeds.Need> needed, Inventory inventory) {
        Map<Step, Map<Step, String>> dependencies = StepOrder.dependencies(needed.keySet());
        List<Step> sorted = StepOrder.sort(dependencies.entrySet().stream()
                .collect(Collectors.toMap(Map.Entry::getKey, entry -> entry.getValue().keySet())));
        List<Plan.PlannedStep> planned = new ArrayList<>();
        int java = inventory.java();
        for (Step step : sorted) {
            int after = Math.max(java, step.java());
            StepNeeds.Need need = needed.get(step);
            List<Plan.DependsOn> dependsOn = dependencies.get(step).entrySet().stream()
                    .map(entry -> new Plan.DependsOn(entry.getKey(), entry.getValue())).toList();
            planned.add(new Plan.PlannedStep(planned.size() + 1, step, step.title(), need.reason(), java, after,
                    List.copyOf(need.modules()), step.recipes(), findings(step, inventory), dependsOn));
            java = after;
        }
        return List.copyOf(planned);
    }

    /** Counts what a step has to handle. A file counts once for each package in it that the step changes. */
    private static Map<SeenBy, Long> findings(Step step, Inventory inventory) {
        Map<SeenBy, Long> counts = new EnumMap<>(SeenBy.class);
        for (SeenBy seenBy : SeenBy.values()) {
            long places = inventory.findings().stream()
                    .filter(finding -> finding.step() == step && finding.seenBy() == seenBy).count();
            long files = inventory.packages().stream()
                    .filter(use -> use.step() == step && use.kind().seenBy() == seenBy)
                    .mapToLong(use -> use.files().size()).sum();
            counts.put(seenBy, places + files);
        }
        return counts;
    }
}
