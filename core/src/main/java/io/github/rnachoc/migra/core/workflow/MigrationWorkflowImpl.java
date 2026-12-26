package io.github.rnachoc.migra.core.workflow;

import io.github.rnachoc.migra.core.gate.Facts;
import io.github.rnachoc.migra.core.gate.Outcome;
import io.github.rnachoc.migra.core.run.PlannedStep;
import io.temporal.activity.ActivityOptions;
import io.temporal.common.RetryOptions;
import io.temporal.failure.ActivityFailure;
import io.temporal.failure.CanceledFailure;
import io.temporal.workflow.Workflow;
import java.time.Duration;
import java.util.HashSet;
import java.util.Optional;
import java.util.Set;

/**
 * The order of the work. It decides nothing about quality: the gate does, in an activity that also writes it down.
 * Temporal replays this class to recover a run, so it must not read a clock, a file or a random number.
 *
 * @author Ignacio Rodriguez Caro
 */
public class MigrationWorkflowImpl implements MigrationWorkflow {

    private static final Duration STEP_LIMIT = Duration.ofHours(2);
    private static final Duration SILENCE_LIMIT = Duration.ofMinutes(1);
    private static final int TOOL_TRIES = 2;

    private final StepTools tools = Workflow.newActivityStub(StepTools.class, ActivityOptions.newBuilder()
            .setStartToCloseTimeout(STEP_LIMIT)
            .setHeartbeatTimeout(SILENCE_LIMIT)
            .setRetryOptions(RetryOptions.newBuilder().setMaximumAttempts(TOOL_TRIES).build())
            .build());
    // Without a limit of tries: a run must not go on if nobody can write down what it does.
    private final JournalActivities journal = Workflow.newActivityStub(JournalActivities.class,
            ActivityOptions.newBuilder().setStartToCloseTimeout(Duration.ofSeconds(30)).build());

    @Override
    public void migrate(MigrationRequest request) {
        Set<String> ready = new HashSet<>();
        String base = null;
        for (PlannedStep step : request.steps()) {
            Optional<String> missing = step.dependsOn().stream().filter(before -> !ready.contains(before)).findFirst();
            if (missing.isPresent()) {
                journal.blocked(request.run(), step.id(), missing.get());
            } else if (runStep(request, step, base).opensPullRequest()) {
                ready.add(step.id());
                base = step.id();
            }
        }
        journal.finished(request.run());
    }

    /** Tries a step until the gate says anything but {@code RETRY}. */
    private Outcome runStep(MigrationRequest request, PlannedStep step, String base) {
        for (int attempt = 1;; attempt++) {
            Facts facts = measure(new StepAttempt(request.run(), request.target(), step.id(), attempt, base,
                    step.javaBefore(), step.javaAfter()));
            Outcome outcome = journal.decide(request.run(), step.id(), attempt, facts, attempt < request.attempts());
            if (outcome != Outcome.RETRY) {
                return outcome;
            }
        }
    }

    /** Runs the tools. If they fail there are no facts, and the gate passes the step to a person. */
    private Facts measure(StepAttempt attempt) {
        try {
            return tools.run(attempt);
        } catch (ActivityFailure e) {
            if (e.getCause() instanceof CanceledFailure) {
                throw e;
            }
            Workflow.getLogger(MigrationWorkflowImpl.class).warn("the tools failed on step {}", attempt.step());
            return Facts.none();
        }
    }
}
