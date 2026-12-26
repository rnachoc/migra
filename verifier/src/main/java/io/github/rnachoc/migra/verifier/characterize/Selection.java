package io.github.rnachoc.migra.verifier.characterize;

import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * Chooses the test classes that raise the mutation score. Each chosen class kills at least one mutant that neither the
 * tests of the application nor the classes chosen before it kill.
 *
 * @author Ignacio Rodriguez Caro
 */
public final class Selection {

    /** Not meant to be created. */
    private Selection() {
    }

    /**
     * Takes the class that adds most, again and again, until no class adds anything.
     *
     * @param report   a report with every test that kills each mutant
     * @param proposed the classes to choose from
     * @return the chosen classes, each one with the number of mutants that it added
     */
    public static Map<String, Integer> choose(MutationReport report, List<String> proposed) {
        Map<String, Set<Integer>> kills = new TreeMap<>();
        for (int i = 0; i < report.mutants().size(); i++) {
            Set<String> killers = report.mutants().get(i).killers();
            if (proposed.containsAll(killers)) {
                for (String killer : killers) {
                    kills.computeIfAbsent(killer, _ -> new HashSet<>()).add(i);
                }
            }
        }
        Map<String, Integer> chosen = new LinkedHashMap<>();
        while (true) {
            // The names are in order, so the first of two equal classes is always the same one.
            Map.Entry<String, Set<Integer>> best = null;
            for (Map.Entry<String, Set<Integer>> candidate : kills.entrySet()) {
                if (best == null || candidate.getValue().size() > best.getValue().size()) {
                    best = candidate;
                }
            }
            if (best == null || best.getValue().isEmpty()) {
                return chosen;
            }
            Set<Integer> added = Set.copyOf(best.getValue());
            chosen.put(best.getKey(), added.size());
            kills.values().forEach(mutants -> mutants.removeAll(added));
        }
    }
}
