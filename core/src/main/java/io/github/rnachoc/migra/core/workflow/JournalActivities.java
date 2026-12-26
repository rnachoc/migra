package io.github.rnachoc.migra.core.workflow;

import io.github.rnachoc.migra.core.gate.Facts;
import io.temporal.activity.ActivityInterface;
import java.util.UUID;

/**
 * What a workflow asks {@code run.RunJournal} to decide and to write down.
 *
 * @author Ignacio Rodriguez Caro
 */
@ActivityInterface(namePrefix = "journal-")
public interface JournalActivities {

    /** Asks the gate about an attempt and stores its answer. */
    Verdict decide(UUID run, String step, int attempt, Facts facts, boolean attemptsLeft);

    /** Stores the pull request of a step. */
    void published(UUID run, String step, long number);

    /** Stores that a step passed the gate and its pull request could not be opened. */
    void notPublished(UUID run, String step);

    /** Stores that a step cannot start because of another one. */
    void blocked(UUID run, String step, String because);

    /** Stores the end of the run. */
    void finished(UUID run);
}
