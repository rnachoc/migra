package io.github.rnachoc.migra.core.run;

import io.github.rnachoc.migra.core.gate.Finding;
import io.github.rnachoc.migra.core.gate.Outcome;
import java.util.List;
import java.util.Map;

/**
 * A step of a run with its decisions.
 *
 * @param plan        what the plan says about it
 * @param status      where it is
 * @param decisions   what the gate said about each attempt, oldest first
 * @param pullRequest number of its pull request, or null
 * @author Ignacio Rodriguez Caro
 */
public record RunStep(PlannedStep plan, StepStatus status, List<Attempt> decisions, Long pullRequest) {

    /** Copies the list. */
    public RunStep {
        decisions = List.copyOf(decisions);
    }

    /**
     * The decision about one attempt.
     *
     * @param attempt     number of the attempt, from 1
     * @param outcome     what the gate said
     * @param facts       the numbers that it saw
     * @param findings    the rules that did not hold
     * @param rulesSha256 hash of the rules
     */
    public record Attempt(int attempt, Outcome outcome, Map<String, Long> facts, List<Finding> findings,
            String rulesSha256) {
    }
}
