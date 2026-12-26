package io.github.rnachoc.migra.core.gate;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * Every outcome of the gate and every rule, with the file of rules that Migra ships.
 *
 * @author Ignacio Rodriguez Caro
 */
class GateTest {

    private static final Map<String, Long> GOOD = Map.of("cheats.blocked", 0L, "recipes.exit_status", 0L,
            "recipes.unresolved", 0L, "build.exit_status", 0L, "tests.before", 60L, "tests.run", 60L,
            "tests.failed", 0L, "goal.missing", 0L, "agent.gave_up", 0L, "injections.suspected", 0L);

    private final Gate gate = new Gate(RuleSet.load());

    /** Returns good facts with one of them changed. A null takes the fact away. */
    private static Facts with(String name, Long value) {
        Map<String, Long> facts = new HashMap<>(GOOD);
        if (value == null) {
            facts.remove(name);
        } else {
            facts.put(name, value);
        }
        return Facts.of(facts);
    }

    /** Without anything to say, the pull request opens. */
    @Test
    void opensWhenEveryRuleHolds() {
        Decision decision = gate.decide(Facts.of(GOOD), true);

        assertThat(decision.outcome()).isEqualTo(Outcome.OPEN_PR);
        assertThat(decision.findings()).isEmpty();
        assertThat(decision.rulesSha256()).hasSize(64);
    }

    /** Each rule at the first value that breaks it, with attempts left and without. */
    @ParameterizedTest
    @CsvSource({
            "cheats.blocked,       1, no-cheat-attempt, ABORT_STEP,      ABORT_STEP",
            "recipes.exit_status,  1, recipes-ran,      ESCALATE,        ESCALATE",
            "agent.gave_up,        1, agent-has-an-idea, ESCALATE,       ESCALATE",
            "build.exit_status,    1, builds,           RETRY,           ESCALATE",
            "tests.failed,         1, tests-pass,       RETRY,           ESCALATE",
            "tests.run,           59, no-test-lost,     RETRY,           ESCALATE",
            "goal.missing,         1, goal-reached,     RETRY,           ESCALATE",
            "recipes.unresolved,   1, recipes-complete, OPEN_PR_FLAGGED, OPEN_PR_FLAGGED",
            "injections.suspected, 1, no-text-for-agents, OPEN_PR_FLAGGED, OPEN_PR_FLAGGED"})
    void eachRuleHasItsOutcome(String fact, long value, String rule, Outcome withAttempts, Outcome atTheEnd) {
        Decision decision = gate.decide(with(fact, value), true);

        assertThat(decision.outcome()).isEqualTo(withAttempts);
        assertThat(decision.findings()).extracting(Finding::rule).containsExactly(rule);
        assertThat(decision.findings().getFirst().measured()).isTrue();
        assertThat(decision.findings().getFirst().actual()).isEqualTo(value);
        assertThat(gate.decide(with(fact, value), false).outcome()).isEqualTo(atTheEnd);
    }

    /** The table above has every rule of the file. A new rule needs a new line there. */
    @Test
    void everyRuleIsTested() {
        assertThat(RuleSet.load().rules()).extracting(Rule::id).containsExactlyInAnyOrder("no-cheat-attempt",
                "recipes-ran", "builds", "tests-pass", "no-test-lost", "goal-reached", "recipes-complete",
                "agent-has-an-idea", "no-text-for-agents");
    }

    /** More tests than before are fine. */
    @Test
    void acceptsMoreTests() {
        assertThat(gate.decide(with("tests.run", 61L), false).outcome()).isEqualTo(Outcome.OPEN_PR);
    }

    /** A fact that nobody measured never opens a pull request, whatever its rule leads to. */
    @Test
    void neverOpensWithoutAFact() {
        for (String fact : GOOD.keySet()) {
            Decision decision = gate.decide(with(fact, null), true);

            assertThat(decision.outcome()).as(fact).isEqualTo(Outcome.ESCALATE);
            assertThat(decision.findings()).as(fact).singleElement()
                    .satisfies(finding -> assertThat(finding.measured()).isFalse());
        }
        assertThat(gate.decide(Facts.none(), true).outcome()).isEqualTo(Outcome.ESCALATE);
    }

    /** A build that fails measures no tests, and the agent can repair it. */
    @Test
    void retriesABuildThatMeasuredNothingElse() {
        Facts facts = Facts.of(Map.of("cheats.blocked", 0L, "recipes.exit_status", 0L, "recipes.unresolved", 0L,
                "agent.gave_up", 0L, "injections.suspected", 0L, "build.exit_status", 1L));

        assertThat(gate.decide(facts, true).outcome()).isEqualTo(Outcome.RETRY);
        assertThat(gate.decide(facts, false).outcome()).isEqualTo(Outcome.ESCALATE);
    }

    /** A cheat stops the step, even if the build also fails. */
    @Test
    void theHardestRuleWins() {
        Map<String, Long> facts = new HashMap<>(GOOD);
        facts.put("cheats.blocked", 2L);
        facts.put("recipes.exit_status", 1L);
        facts.put("build.exit_status", 1L);
        facts.put("recipes.unresolved", 1L);

        Decision decision = gate.decide(Facts.of(facts), true);

        assertThat(decision.outcome()).isEqualTo(Outcome.ABORT_STEP);
        assertThat(decision.findings()).extracting(Finding::rule)
                .isEqualTo(List.of("no-cheat-attempt", "recipes-ran", "builds", "recipes-complete"));
    }

    /** If nobody looked for cheats, another attempt would hide them. */
    @Test
    void doesNotRetryWhenNobodyLookedForCheats() {
        Map<String, Long> facts = new HashMap<>(GOOD);
        facts.remove("cheats.blocked");
        facts.put("tests.failed", 1L);

        assertThat(gate.decide(Facts.of(facts), true).outcome()).isEqualTo(Outcome.ESCALATE);
    }
}
