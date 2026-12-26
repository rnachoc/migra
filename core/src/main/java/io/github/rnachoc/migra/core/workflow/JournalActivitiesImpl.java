package io.github.rnachoc.migra.core.workflow;

import io.github.rnachoc.migra.core.gate.Facts;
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
    public Verdict decide(UUID run, String step, int attempt, Facts facts, boolean attemptsLeft) {
        return Verdict.of(journal.decide(run, step, attempt, facts, attemptsLeft));
    }

    @Override
    public void published(UUID run, String step, long number) {
        journal.published(run, step, number);
    }

    @Override
    public void notPublished(UUID run, String step) {
        journal.notPublished(run, step);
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
