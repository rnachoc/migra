package io.github.rnachoc.migra.core.gate;

import io.github.rnachoc.migra.core.audit.Sha256;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;

/**
 * The rules of the gate, read from a file inside the jar. They are not part of the configuration of Spring on purpose:
 * an environment variable must not be able to change what green means.
 *
 * @param rules  the rules, in the order of the file
 * @param sha256 hash of the file
 * @author Ignacio Rodriguez Caro
 */
public record RuleSet(List<Rule> rules, String sha256) {

    private static final String FILE = "/gate-rules.yaml";
    private static final Set<String> KEYS = Set.of("id", "fact", "at_most", "at_least", "otherwise", "hint");

    /** Copies the rules and checks that there are some, with different names. */
    public RuleSet {
        rules = List.copyOf(rules);
        Set<String> ids = new HashSet<>();
        if (rules.isEmpty() || !rules.stream().allMatch(rule -> ids.add(rule.id()))) {
            throw new IllegalArgumentException("the gate needs rules with different names");
        }
    }

    /** Reads the rules that come with this version of Migra. */
    public static RuleSet load() {
        try (InputStream file = RuleSet.class.getResourceAsStream(FILE)) {
            return parse(new String(file.readAllBytes(), StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** Reads rules from YAML. Anything that is not exactly a rule is an error, because a typo could open the gate. */
    static RuleSet parse(String yaml) {
        Object document = new Yaml(new SafeConstructor(new LoaderOptions())).load(yaml);
        if (!(document instanceof Map<?, ?> root) || !root.keySet().equals(Set.of("rules"))
                || !(root.get("rules") instanceof List<?> entries)) {
            throw new IllegalArgumentException("the file of the gate has a list called rules and nothing else");
        }
        return new RuleSet(entries.stream().map(RuleSet::rule).toList(), Sha256.hex(yaml));
    }

    /** Reads one rule. */
    private static Rule rule(Object entry) {
        if (!(entry instanceof Map<?, ?> fields) || !KEYS.containsAll(fields.keySet())) {
            throw new IllegalArgumentException("a rule has a field that the gate does not know: " + entry);
        }
        boolean atMost = fields.containsKey("at_most");
        if (atMost == fields.containsKey("at_least")) {
            throw new IllegalArgumentException("a rule has either at_most or at_least: " + entry);
        }
        Object limit = fields.get(atMost ? "at_most" : "at_least");
        return new Rule(text(fields, "id"), text(fields, "fact"), atMost ? Rule.Bound.AT_MOST : Rule.Bound.AT_LEAST,
                limit instanceof Integer number ? new Rule.Limit(number.longValue(), null)
                        : new Rule.Limit(null, String.valueOf(limit)),
                Severity.valueOf(text(fields, "otherwise").toUpperCase(Locale.ROOT)), text(fields, "hint"));
    }

    /** Returns a field that has to be text. */
    private static String text(Map<?, ?> fields, String name) {
        if (fields.get(name) instanceof String value && !value.isBlank()) {
            return value;
        }
        throw new IllegalArgumentException("a rule has no " + name + ": " + fields);
    }
}
