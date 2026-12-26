package io.github.rnachoc.migra.core.gate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Reads files of rules, good and bad.
 *
 * @author Ignacio Rodriguez Caro
 */
class RuleSetTest {

    private static final String RULE = "{id: a, fact: tests.failed, at_most: 0, otherwise: retry, hint: h}";

    /** A limit is a number or another fact. */
    @Test
    void readsBothKindsOfLimit() {
        RuleSet rules = RuleSet.parse("rules: [" + RULE
                + ", {id: b, fact: tests.run, at_least: tests.before, otherwise: flag, hint: h}]");

        assertThat(rules.rules()).containsExactly(
                new Rule("a", "tests.failed", Rule.Bound.AT_MOST, new Rule.Limit(0L, null), Severity.RETRY, "h"),
                new Rule("b", "tests.run", Rule.Bound.AT_LEAST, new Rule.Limit(null, "tests.before"), Severity.FLAG,
                        "h"));
    }

    /** The hash belongs to the text, so a change of a comment also changes it. */
    @Test
    void hashesTheFile() {
        assertThat(RuleSet.parse("rules: [" + RULE + "]").sha256())
                .isNotEqualTo(RuleSet.parse("rules: [" + RULE + "] #").sha256());
    }

    /** A typo must not open the gate. */
    @ParameterizedTest
    @ValueSource(strings = {
            "", "rules: []", "rules: x", "[]",
            "rules: [" + RULE + "]\nother: 1",
            "rules: [" + RULE + ", " + RULE + "]",
            "rules: [x]",
            "rules: [{id: a, fact: tests.failed, at_most: 0, otherwise: retry, hint: h, unless: b}]",
            "rules: [{id: a, fact: tests.failed, otherwise: retry, hint: h}]",
            "rules: [{id: a, fact: tests.failed, at_most: 0, at_least: 0, otherwise: retry, hint: h}]",
            "rules: [{id: a, fact: tests.failed, at_most: 0.5, otherwise: retry, hint: h}]",
            "rules: [{id: a, fact: tests, at_most: 0, otherwise: retry, hint: h}]",
            "rules: [{id: a, fact: tests.failed, at_most: 0, otherwise: ignore, hint: h}]",
            "rules: [{id: a, fact: tests.failed, at_most: 0, otherwise: retry}]"})
    void refusesAnythingElse(String yaml) {
        assertThatIllegalArgumentException().isThrownBy(() -> RuleSet.parse(yaml));
    }

    /** YAML can name classes to create. This file cannot. */
    @Test
    void refusesTypesOfJava() {
        assertThatThrownBy(() -> RuleSet.parse("rules: !!java.util.ArrayList []")).isInstanceOf(RuntimeException.class);
    }
}
