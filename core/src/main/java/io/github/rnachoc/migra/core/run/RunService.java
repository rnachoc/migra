package io.github.rnachoc.migra.core.run;

import io.github.rnachoc.migra.core.audit.AuditEntry;
import io.github.rnachoc.migra.core.audit.AuditLog;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Starts runs and answers questions about them.
 *
 * @author Ignacio Rodriguez Caro
 */
@Service
public class RunService {

    private static final Logger LOG = LoggerFactory.getLogger(RunService.class);
    private static final int PAGE = 50;

    private final PlanReader plans;
    private final RunJournal journal;
    private final RunRepository runs;
    private final RunStarter starter;
    private final AuditLog audit;

    /** Spring passes the parts. */
    RunService(PlanReader plans, RunJournal journal, RunRepository runs, RunStarter starter, AuditLog audit) {
        this.plans = plans;
        this.journal = journal;
        this.runs = runs;
        this.starter = starter;
        this.audit = audit;
    }

    /** Starts a run for an application that has a plan. */
    public Run start(String target, String startedBy) {
        List<PlannedStep> steps = plans.read(target).orElseThrow(() -> new NotFoundException("no plan for " + target));
        UUID id = UUID.randomUUID();
        // Stored first: a workflow must never run without a row and a line in the audit log.
        journal.started(id, target, startedBy, steps);
        try {
            starter.start(id, target, steps);
        } catch (RuntimeException e) {
            LOG.error("run {} could not start", id, e);
            journal.finished(id, RunStatus.FAILED);
            throw new EngineUnavailableException(e);
        }
        return runs.findRun(id).orElseThrow();
    }

    /** Returns the newest runs. */
    public List<Run> list() {
        return runs.findRuns(PAGE);
    }

    /** Returns a run with its steps. */
    public RunDetails get(UUID id) {
        return new RunDetails(find(id), runs.findSteps(id));
    }

    /** Returns the lines of the audit log about a run, after a position. */
    public List<AuditEntry> audit(UUID id, long afterSeq) {
        return audit.find(find(id).id().toString(), afterSeq);
    }

    /** Returns a run or fails. */
    private Run find(UUID id) {
        return runs.findRun(id).orElseThrow(() -> new NotFoundException("no run " + id));
    }

    /** There is no such run or plan. */
    static final class NotFoundException extends RuntimeException {

        /** Creates it with a message for the caller. */
        NotFoundException(String message) {
            super(message);
        }
    }

    /** Temporal does not answer. */
    static final class EngineUnavailableException extends RuntimeException {

        /** Creates it with its cause. */
        EngineUnavailableException(Throwable cause) {
            super("the workflow engine does not answer", cause);
        }
    }
}
