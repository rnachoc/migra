package io.github.rnachoc.migra.core.gate;

import java.util.List;

/**
 * The answer of the gate for one attempt.
 *
 * @param outcome     what happens now
 * @param findings    the rules that do not hold, in the order of the file
 * @param rulesSha256 hash of the file with the rules, so that a reader knows which version decided
 * @author Ignacio Rodriguez Caro
 */
public record Decision(Outcome outcome, List<Finding> findings, String rulesSha256) {

    /** Copies the list. */
    public Decision {
        findings = List.copyOf(findings);
    }
}
