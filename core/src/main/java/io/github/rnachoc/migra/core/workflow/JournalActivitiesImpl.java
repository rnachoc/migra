package io.github.rnachoc.migra.core.workflow;

import io.github.rnachoc.migra.core.gate.Facts;
import io.github.rnachoc.migra.core.gate.Outcome;
import io.github.rnachoc.migra.core.run.RunJournal;
import io.github.rnachoc.migra.core.run.RunStatus;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * Passes the calls of the workflow to the journal.
 *
 * @author Ignacio Rodriguez Caro
 */
@Component
class JournalActivitiesImpl implements JournalActivities {

    private final RunJournal journal;

    /** Spring passes the journal. */
    JournalActivitiesImpl(RunJournal journal) {
        this.journal = journal;
    }

    @Override
    public Outcome decide(UUID run, String step, int attempt, Facts facts, boolean attemptsLeft) {
        return journal.decide(run, step, attempt, facts, attemptsLeft).outcome();
    }

    @Override
    public void blocked(UUID run, String step, String because) {
        journal.blocked(run, step, because);
    }

    @Override
    public void finished(UUID run) {
        journal.finished(run, RunStatus.FINISHED);
    }
}
