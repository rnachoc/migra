package io.github.rnachoc.migra.core.gate;

import java.util.Map;

/**
 * The facts of a step without any problem, for the tests that change one of them.
 *
 * @author Ignacio Rodriguez Caro
 */
public final class GoodFacts {

    /** Every fact that a rule asks for. */
    public static final Map<String, Long> ALL = Map.ofEntries(Map.entry("cheats.blocked", 0L),
            Map.entry("recipes.exit_status", 0L), Map.entry("recipes.unresolved", 0L),
            Map.entry("agent.gave_up", 0L), Map.entry("injections.suspected", 0L),
            Map.entry("build.exit_status", 0L), Map.entry("tests.before", 60L), Map.entry("tests.run", 60L),
            Map.entry("tests.failed", 0L), Map.entry("goal.missing", 0L), Map.entry("replay.different", 0L),
            Map.entry("net.tests_failed", 0L), Map.entry("net.tests_lost", 0L), Map.entry("net.mutation_score", 80L),
            Map.entry("cves.added", 0L), Map.entry("latency.p95_increase", 10L));

    /** Has no instances. */
    private GoodFacts() {
    }
}
