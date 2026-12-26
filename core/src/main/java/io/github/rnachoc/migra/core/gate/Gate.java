package io.github.rnachoc.migra.core.gate;

import java.util.List;

/**
 * Decides what happens with a step (ADR 0002). It has no state, no clock and no input besides its arguments, so the
 * same facts and rules always give the same decision.
 *
 * @author Ignacio Rodriguez Caro
 */
public final class Gate {

    private final RuleSet rules;

    /** Creates a gate for some rules. */
    public Gate(RuleSet rules) {
        this.rules = rules;
    }

    /** Decides about one attempt. The step has more attempts, or this was the last one. */
    public Decision decide(Facts facts, boolean attemptsLeft) {
        List<Finding> findings = rules.rules().stream().flatMap(rule -> rule.check(facts).stream()).toList();
        return new Decision(outcome(findings, attemptsLeft), findings, rules.sha256());
    }

    /** Picks the outcome. The order of the questions is the decision, so it is spelled out here. */
    private static Outcome outcome(List<Finding> findings, boolean attemptsLeft) {
        if (has(findings, Severity.ABORT, true)) {
            return Outcome.ABORT_STEP;
        }
        // Nobody knows if a hard rule was broken. Another attempt would hide that.
        if (has(findings, Severity.ABORT, false) || has(findings, Severity.ESCALATE, true)) {
            return Outcome.ESCALATE;
        }
        // A build that fails leaves its tests unmeasured. The failure is what the agent can repair.
        if (has(findings, Severity.RETRY, true)) {
            return attemptsLeft ? Outcome.RETRY : Outcome.ESCALATE;
        }
        if (findings.stream().anyMatch(finding -> !finding.measured())) {
            return Outcome.ESCALATE;
        }
        return findings.isEmpty() ? Outcome.OPEN_PR : Outcome.OPEN_PR_FLAGGED;
    }

    /** Says if there is a finding of this kind. */
    private static boolean has(List<Finding> findings, Severity severity, boolean measured) {
        return findings.stream().anyMatch(finding -> finding.severity() == severity && finding.measured() == measured);
    }
}
