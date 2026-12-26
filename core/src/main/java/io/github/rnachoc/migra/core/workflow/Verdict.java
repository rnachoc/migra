package io.github.rnachoc.migra.core.workflow;

import io.github.rnachoc.migra.core.gate.Decision;
import io.github.rnachoc.migra.core.gate.Finding;
import io.github.rnachoc.migra.core.gate.Outcome;
import java.util.List;

/**
 * What a workflow needs to know of a decision. The facts behind it stay in the database.
 *
 * @param outcome     what happens now
 * @param brokenRules names of the rules that do not hold
 * @author Ignacio Rodriguez Caro
 */
public record Verdict(Outcome outcome, List<String> brokenRules) {

    /** Takes the names out of a decision. */
    static Verdict of(Decision decision) {
        return new Verdict(decision.outcome(), decision.findings().stream().map(Finding::rule).toList());
    }
}
