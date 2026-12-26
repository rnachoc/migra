package io.github.rnachoc.migra.verifier.compare;

import static org.junit.jupiter.api.Assertions.assertThrows;

import io.github.rnachoc.migra.verifier.VerifierException;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Tests that a file of rules with a mistake is refused, because a rule that does nothing would not be seen.
 *
 * @author Ignacio Rodriguez Caro
 */
class RulesTest {

    @TempDir
    private Path directory;

    /** Refuses a rule without a reason, with a wrong combination, with an unknown name or with a wrong pattern. */
    @ParameterizedTest
    @ValueSource(strings = {"", "rules:", "rules: [", "other: []",
            "rules: [{name: a, json: /a, action: ignore-value}]",
            "rules: [{name: a, why: ' ', json: /a, action: ignore-value}]",
            "rules: [{why: w, json: /a, action: ignore-value}]",
            "rules: [{name: a, why: w}]",
            "rules: [{name: a, why: w, json: /a}]",
            "rules: [{name: a, why: w, json: /a, text: b, action: ignore-value}]",
            "rules: [{name: a, why: w, json: /a, action: ignore-body}]",
            "rules: [{name: a, why: w, text: b, action: ignore-value}]",
            "rules: [{name: a, why: w, text: b}]",
            "rules: [{name: a, why: w, text: b, replace: c, action: ignore-body}]",
            "rules: [{name: a, why: w, json: /a, action: forget}]",
            "rules: [{name: a, why: w, json: a, action: ignore-value}]",
            "rules: [{name: a, why: w, text: '(', replace: b}]",
            "rules: [{name: a, why: w, jsn: /a, action: ignore-value}]"})
    void refusesAMistake(String yaml) throws IOException {
        Path file = Files.writeString(directory.resolve("rules.yaml"), yaml);

        assertThrows(VerifierException.class, () -> Rules.read(file));
    }

    /** Says that a file is not there. */
    @Test
    void refusesAMissingFile() {
        assertThrows(VerifierException.class, () -> Rules.read(directory.resolve("none.yaml")));
    }
}
