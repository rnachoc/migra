package io.github.rnachoc.migra.rewrite.plan;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * Checks that the steps always form a graph without cycles and that the order respects it.
 *
 * @author Ignacio Rodriguez Caro
 */
class StepOrderTest {

    private static final int ALL_SUBSETS = 1 << Step.values().length;

    /** Returns the steps whose bit is set. */
    private static Set<Step> subset(int bits) {
        Set<Step> steps = EnumSet.noneOf(Step.class);
        for (Step step : Step.values()) {
            if ((bits & 1 << step.ordinal()) != 0) {
                steps.add(step);
            }
        }
        return steps;
    }

    /** Returns, for each step, every step before it in the full graph, directly or not. */
    private static Map<Step, Set<Step>> allBefore() {
        Map<Step, Set<Step>> before = new EnumMap<>(Step.class);
        for (Step step : Step.values()) {
            before.put(step, EnumSet.noneOf(Step.class));
        }
        for (int round = 0; round < Step.values().length; round++) {
            for (StepOrder.Edge edge : StepOrder.EDGES) {
                before.get(edge.after()).add(edge.before());
                before.get(edge.after()).addAll(before.get(edge.before()));
            }
        }
        return before;
    }

    /** Puts the steps of a set in order. */
    private static List<Step> sort(Map<Step, Map<Step, String>> dependencies) {
        Map<Step, Set<Step>> graph = new EnumMap<>(Step.class);
        dependencies.forEach((step, before) -> graph.put(step, before.keySet()));
        return StepOrder.sort(graph);
    }

    /**
     * Whatever steps an application needs, each one comes after all that the full graph puts before it. This also shows
     * that there is no cycle and that a missing step does not lose an order.
     */
    @Test
    void everySubsetHasAnOrderThatRespectsEveryDependency() {
        Map<Step, Set<Step>> before = allBefore();
        for (int bits = 0; bits < ALL_SUBSETS; bits++) {
            Set<Step> steps = subset(bits);
            List<Step> sorted = sort(StepOrder.dependencies(steps));
            assertEquals(steps.size(), sorted.size());
            assertTrue(steps.containsAll(sorted));
            for (int i = 0; i < sorted.size(); i++) {
                for (Step later : sorted.subList(i + 1, sorted.size())) {
                    assertFalse(before.get(sorted.get(i)).contains(later), () -> steps + " gives " + sorted);
                }
            }
        }
    }

    /** The dependencies alone give the order, so the list of the plan is enough to run steps at the same time. */
    @Test
    void theDependenciesOfEverySubsetHoldTheWholeOrder() {
        Map<Step, Set<Step>> before = allBefore();
        for (int bits = 0; bits < ALL_SUBSETS; bits++) {
            Set<Step> steps = subset(bits);
            Map<Step, Map<Step, String>> dependencies = StepOrder.dependencies(steps);
            Map<Step, Set<Step>> reached = new EnumMap<>(Step.class);
            for (Step step : sort(dependencies)) {
                Set<Step> all = EnumSet.noneOf(Step.class);
                dependencies.get(step).keySet().forEach(direct -> {
                    all.add(direct);
                    all.addAll(reached.get(direct));
                });
                reached.put(step, all);
                Set<Step> expected = EnumSet.copyOf(before.get(step));
                expected.retainAll(steps);
                assertEquals(expected, all, () -> step + " in " + steps);
            }
        }
    }

    /** Every edge says why and where that was read, and no edge is there twice. */
    @Test
    void everyEdgeHasAReason() {
        for (StepOrder.Edge edge : StepOrder.EDGES) {
            assertFalse(edge.reason().isBlank());
            assertTrue(edge.source().startsWith("https://") || edge.source().startsWith("docs/adr/"));
        }
        assertEquals(StepOrder.EDGES.size(),
                StepOrder.EDGES.stream().map(edge -> edge.before() + ">" + edge.after()).distinct().count());
    }

    /** An order through a step that is not needed says so. */
    @Test
    void explainsAnOrderThroughAMissingStep() {
        Map<Step, Map<Step, String>> dependencies = StepOrder.dependencies(EnumSet.of(Step.JAVA_11, Step.JAVA_25));

        assertEquals(Map.of(Step.JAVA_11, "it comes before java-17, which this application does not need"),
                dependencies.get(Step.JAVA_25));
    }

    /** A graph with a cycle is refused instead of giving part of an order. */
    @Test
    void refusesACycle() {
        Map<Step, Set<Step>> cycle = Map.of(Step.JAVA_11, Set.of(Step.JAVA_17), Step.JAVA_17, Set.of(Step.JAVA_11),
                Step.JAVA_25, Set.of());

        assertThrows(IllegalStateException.class, () -> StepOrder.sort(cycle));
    }

    /** Each release of the migration has one step. */
    @Test
    void findsTheStepOfARelease() {
        assertEquals(Step.JAVA_17, Step.forJava(17));
        assertThrows(IllegalArgumentException.class, () -> Step.forJava(21));
    }
}
