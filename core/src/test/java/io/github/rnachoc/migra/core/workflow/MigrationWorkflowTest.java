package io.github.rnachoc.migra.core.workflow;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.rnachoc.migra.core.gate.Facts;
import io.github.rnachoc.migra.core.gate.Gate;
import io.github.rnachoc.migra.core.gate.Outcome;
import io.github.rnachoc.migra.core.gate.RuleSet;
import io.github.rnachoc.migra.core.run.PlannedStep;
import io.temporal.client.WorkflowOptions;
import io.temporal.testing.TestWorkflowEnvironment;
import io.temporal.worker.Worker;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Runs the workflow in the test server of Temporal, with the real gate and tools that answer what a test says.
 *
 * @author Ignacio Rodriguez Caro
 */
class MigrationWorkflowTest {

    private static final UUID RUN = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final Map<String, Long> GOOD = Map.of("cheats.blocked", 0L, "recipes.exit_status", 0L,
            "recipes.unresolved", 0L, "build.exit_status", 0L, "tests.before", 1L, "tests.run", 1L, "tests.failed", 0L,
            "goal.missing", 0L, "agent.gave_up", 0L, "injections.suspected", 0L);

    private final List<String> journal = Collections.synchronizedList(new ArrayList<>());
    private final List<StepAttempt> calls = Collections.synchronizedList(new ArrayList<>());
    private final Map<String, Map<String, Long>> changes = new HashMap<>();
    private TestWorkflowEnvironment temporal;

    /** Starts the test server. */
    @BeforeEach
    void start() {
        temporal = TestWorkflowEnvironment.newInstance();
        Worker worker = temporal.newWorker(TemporalConfiguration.QUEUE);
        worker.registerWorkflowImplementationTypes(MigrationWorkflowImpl.class);
        worker.registerActivitiesImplementations(new ScriptedTools(), new RecordingJournal());
        temporal.start();
    }

    /** Stops it. */
    @AfterEach
    void stop() {
        temporal.close();
    }

    /** Runs a plan to its end. */
    private void migrate(int attempts, PlannedStep... steps) {
        temporal.getWorkflowClient().newWorkflowStub(MigrationWorkflow.class,
                WorkflowOptions.newBuilder().setTaskQueue(TemporalConfiguration.QUEUE).build())
                .migrate(new MigrationRequest(RUN, "app", List.of(steps), attempts));
    }

    /** Creates a step on Java 8. */
    private static PlannedStep step(String id, String... before) {
        return new PlannedStep(id, 8, 8, List.of(before));
    }

    /** Each step continues the code of the last one that is ready. */
    @Test
    void stepsBuildOnEachOther() {
        migrate(1, step("a"), step("b", "a"));

        assertThat(journal).containsExactly("a 1 OPEN_PR", "b 1 OPEN_PR", "finished");
        assertThat(calls).extracting(StepAttempt::base).containsExactly(null, "a");
    }

    /** What depends on a step without a pull request does not start. The rest goes on from the last good code. */
    @Test
    void aFailedStepBlocksOnlyWhatDependsOnIt() {
        changes.put("b/1", Map.of("build.exit_status", 1L));

        migrate(1, step("a"), step("b", "a"), step("c", "a", "b"), step("d", "c"), step("e", "a"));

        assertThat(journal).containsExactly("a 1 OPEN_PR", "b 1 ESCALATE", "c blocked by b", "d blocked by c",
                "e 1 OPEN_PR", "finished");
        assertThat(calls).extracting(StepAttempt::step, StepAttempt::base).last()
                .hasToString("(\"e\", \"a\")");
    }

    /** A step gets as many attempts as its budget has. */
    @Test
    void retriesInsideTheBudget() {
        changes.put("a/1", Map.of("tests.failed", 2L));
        changes.put("b/1", Map.of("tests.failed", 2L));
        changes.put("b/2", Map.of("tests.failed", 1L));

        migrate(2, step("a"), step("b"));

        assertThat(journal).containsExactly("a 1 RETRY", "a 2 OPEN_PR", "b 1 RETRY", "b 2 ESCALATE", "finished");
    }

    /** A cheat ends the step at once, with attempts left. */
    @Test
    void aCheatStopsTheStep() {
        changes.put("a/1", Map.of("cheats.blocked", 1L));

        migrate(5, step("a"), step("b", "a"));

        assertThat(journal).containsExactly("a 1 ABORT_STEP", "b blocked by a", "finished");
    }

    /** Tools that fail are not a green step. They are tried twice, and then a person gets it. */
    @Test
    void toolsThatFailEscalate() {
        changes.put("a/1", null);

        migrate(3, step("a"));

        assertThat(journal).containsExactly("a 1 ESCALATE", "finished");
        assertThat(calls).hasSize(2);
    }

    /** Tools that give good facts, except where the test says something else. */
    private final class ScriptedTools implements StepTools {

        @Override
        public Facts run(StepAttempt attempt) {
            calls.add(attempt);
            String key = attempt.step() + "/" + attempt.attempt();
            if (changes.containsKey(key) && changes.get(key) == null) {
                throw new IllegalStateException("the sandbox does not start");
            }
            Map<String, Long> facts = new HashMap<>(GOOD);
            facts.putAll(changes.getOrDefault(key, Map.of()));
            return Facts.of(facts);
        }
    }

    /** A journal with the real gate that writes to a list. */
    private final class RecordingJournal implements JournalActivities {

        private final Gate gate = new Gate(RuleSet.load());

        @Override
        public Outcome decide(UUID run, String step, int attempt, Facts facts, boolean attemptsLeft) {
            Outcome outcome = gate.decide(facts, attemptsLeft).outcome();
            journal.add(step + " " + attempt + " " + outcome);
            return outcome;
        }

        @Override
        public void blocked(UUID run, String step, String because) {
            journal.add(step + " blocked by " + because);
        }

        @Override
        public void finished(UUID run) {
            journal.add("finished");
        }
    }
}
