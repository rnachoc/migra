package io.github.rnachoc.migra.core.run;

import io.github.rnachoc.migra.core.audit.AuditLog;
import io.github.rnachoc.migra.core.event.Events;
import io.github.rnachoc.migra.core.gate.Decision;
import io.github.rnachoc.migra.core.gate.Facts;
import io.github.rnachoc.migra.core.gate.Finding;
import io.github.rnachoc.migra.core.gate.Gate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Writes down everything that happens in a run. Each method is one transaction with the state, the audit log and the
 * event. Temporal can call a method again after a failure, so each one does its work only once.
 *
 * @author Ignacio Rodriguez Caro
 */
@Service
public class RunJournal {

    /** The name in the audit log for what no person asked for. */
    public static final String MIGRA = "migra";

    private final RunRepository runs;
    private final AuditLog audit;
    private final Events events;
    private final Gate gate;

    /** Spring passes the parts. */
    RunJournal(RunRepository runs, AuditLog audit, Events events, Gate gate) {
        this.runs = runs;
        this.audit = audit;
        this.events = events;
        this.gate = gate;
    }

    /** Stores a new run. */
    @Transactional
    public void started(UUID run, String target, String startedBy, List<PlannedStep> steps) {
        runs.insert(run, target, startedBy, steps);
        write(startedBy, "RUN_STARTED", run, Map.of("target", target, "steps",
                steps.stream().map(PlannedStep::id).toList()));
    }

    /** Asks the gate about an attempt and stores the answer. A second call returns the stored one. */
    @Transactional
    public Decision decide(UUID run, String step, int attempt, Facts facts, boolean attemptsLeft) {
        return runs.findDecision(run, step, attempt).orElseGet(() -> {
            Decision decision = gate.decide(facts, attemptsLeft);
            runs.insertDecision(run, step, attempt, facts, decision);
            runs.updateStep(run, step, StepStatus.after(decision.outcome()));
            write(MIGRA, "GATE_DECISION", run, Map.of("step", step, "attempt", attempt, "outcome", decision.outcome(),
                    "facts", facts.values(), "broken_rules", decision.findings().stream().map(Finding::rule).toList(),
                    "rules_sha256", decision.rulesSha256()));
            return decision;
        });
    }

    /** Stores the pull request of a step that passed the gate. */
    @Transactional
    public void published(UUID run, String step, long number) {
        if (runs.insertPullRequest(run, step, number)) {
            write(MIGRA, "PULL_REQUEST_OPENED", run, Map.of("step", step, "number", number));
        }
    }

    /** Stores that nobody could open the pull request of a step. A person has to look at it. */
    @Transactional
    public void notPublished(UUID run, String step) {
        if (runs.updateStep(run, step, StepStatus.ESCALATED)) {
            write(MIGRA, "PULL_REQUEST_FAILED", run, Map.of("step", step));
        }
    }

    /** Stores that a step cannot start because of another one. */
    @Transactional
    public void blocked(UUID run, String step, String because) {
        if (runs.updateStep(run, step, StepStatus.BLOCKED)) {
            write(MIGRA, "STEP_BLOCKED", run, Map.of("step", step, "because", because));
        }
    }

    /** Stores the end of a run. */
    @Transactional
    public void finished(UUID run, RunStatus status) {
        if (runs.finish(run, status)) {
            write(MIGRA, "RUN_" + status, run, Map.of());
        }
    }

    /** Writes the same thing to the audit log and to the outbox. */
    private void write(String actor, String type, UUID run, Map<String, ?> details) {
        events.publish(run, type, details, audit.append(actor, type, run.toString(), details));
    }
}
