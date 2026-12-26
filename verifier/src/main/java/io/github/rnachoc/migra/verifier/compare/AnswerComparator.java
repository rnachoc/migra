package io.github.rnachoc.migra.verifier.compare;

import io.github.rnachoc.migra.verifier.traffic.Answer;
import io.github.rnachoc.migra.verifier.traffic.Request;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.StringNode;

/**
 * Compares two answers to the same request after the normalization rules. In JSON, the order of the fields and the way a
 * number is written do not count: {@code 12.50} is {@code 12.5}. Neither does the charset in the type of a JSON answer,
 * because JSON is always UTF-8 (RFC 8259). Everything else does.
 *
 * @author Ignacio Rodriguez Caro
 */
public final class AnswerComparator {

    private static final int MAX_DIFFERENCES = 20;
    private static final String IGNORED = "<ignored>";
    private static final Set<String> ABOUT_THE_BODY = Set.of("cache-control", "content-encoding", "content-type");
    /** A body with the same field twice is compared as text, because a tree would only keep one of them. */
    private static final JsonMapper JSON = JsonMapper.builder().enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS,
            DeserializationFeature.FAIL_ON_READING_DUP_TREE_KEY).build();

    private final Rules rules;
    private final Map<String, Integer> uses = new TreeMap<>();

    /** Creates a comparator. It counts how often each rule changes something. */
    public AnswerComparator(Rules rules) {
        this.rules = rules;
        rules.rules().forEach(rule -> uses.put(rule.name(), 0));
    }

    /** Returns how many answers each rule changed, by the name of the rule. */
    public Map<String, Integer> uses() {
        return Map.copyOf(uses);
    }

    /** Returns the differences between two answers, or none. */
    public List<Difference> compare(Request request, Answer expected, Answer actual) {
        List<Difference> differences = new ArrayList<>();
        if (expected.status() != actual.status()) {
            differences.add(Difference.of("status", String.valueOf(expected.status()), describeStatus(actual)));
        }
        boolean ignoreBody = ignoresBody(request, expected);
        for (String header : new TreeSet<>(rules.headers())) {
            if (ignoreBody && ABOUT_THE_BODY.contains(header)) {
                continue;
            }
            String before = header(expected, header);
            String after = header(actual, header);
            if (!before.equals(after)) {
                differences.add(Difference.of("header " + header, before, after));
            }
        }
        if (!ignoreBody) {
            compareBodies(request, expected, actual, differences);
        }
        return differences.size() <= MAX_DIFFERENCES ? List.copyOf(differences) : shortened(differences);
    }

    /** Says whether a rule leaves out the body, because of what the legacy application answered. */
    private boolean ignoresBody(Request request, Answer expected) {
        String text = expected.body().text();
        for (Rule rule : rules.rules()) {
            if (rule.action() == Rule.Action.IGNORE_BODY && text != null && rule.isFor(request, expected.status())
                    && rule.text().matcher(text).find()) {
                count(rule, true);
                return true;
            }
        }
        return false;
    }

    /** Returns the status of an answer, with the error when there was no answer. */
    private static String describeStatus(Answer answer) {
        return answer.error() == null ? String.valueOf(answer.status()) : "no answer: " + answer.error();
    }

    /** Keeps the first differences and says how many there are. */
    private static List<Difference> shortened(List<Difference> all) {
        List<Difference> first = new ArrayList<>(all.subList(0, MAX_DIFFERENCES));
        first.add(new Difference("and " + (all.size() - MAX_DIFFERENCES) + " more", null, null));
        return List.copyOf(first);
    }

    /** Returns a header as one text. Media types ignore case and spaces. */
    private static String header(Answer answer, String name) {
        String value = String.join(", ", answer.headers().getOrDefault(name, List.of()));
        if (!"content-type".equals(name)) {
            return value;
        }
        String type = value.toLowerCase(Locale.ROOT).replace(" ", "");
        return type.contains("json") ? type.replace(";charset=utf-8", "") : type;
    }

    /** Compares the bodies as JSON when both are, and as text or bytes when not. */
    private void compareBodies(Request request, Answer expected, Answer actual, List<Difference> differences) {
        JsonNode before = json(expected);
        JsonNode after = json(actual);
        if (before != null && after != null) {
            List<Rule> active = rulesFor(request, expected.status());
            compareJson("", normalize(active, before), normalize(active, after), differences);
        } else if (expected.body().text() != null && actual.body().text() != null) {
            List<Rule> active = rulesFor(request, expected.status());
            compareText(normalize(active, expected.body().text()), normalize(active, actual.body().text()), differences);
        } else if (!expected.body().equals(actual.body())) {
            differences.add(Difference.of("body", describeBytes(expected), describeBytes(actual)));
        }
    }

    /** Returns the body as JSON if its type says so and it is. */
    private static JsonNode json(Answer answer) {
        if (!header(answer, "content-type").contains("json") || answer.body().text() == null) {
            return null;
        }
        try {
            JsonNode body = JSON.readTree(answer.body().text());
            return body.isMissingNode() ? null : body;
        } catch (JacksonException _) {
            return null;
        }
    }

    /** Returns the rules that change a part of the body, for one request. */
    private List<Rule> rulesFor(Request request, int legacyStatus) {
        return rules.rules().stream().filter(rule -> rule.action() != Rule.Action.IGNORE_BODY
                && rule.isFor(request, legacyStatus)).toList();
    }

    /** Applies rules to a JSON body. */
    private JsonNode normalize(List<Rule> active, JsonNode body) {
        JsonNode result = body;
        for (Rule rule : active) {
            JsonNode changed = rule.json() == null ? replaceTexts(rule, result)
                    : rule.json().change(result, node -> apply(rule.action(), node));
            count(rule, !changed.equals(result));
            result = changed;
        }
        return result;
    }

    /** Applies the rules for texts to a body that is not JSON. */
    private String normalize(List<Rule> active, String body) {
        String result = body;
        for (Rule rule : active) {
            if (rule.text() != null) {
                String changed = rule.text().matcher(result).replaceAll(rule.replace());
                count(rule, !changed.equals(result));
                result = changed;
            }
        }
        return result;
    }

    /** Counts a rule that changed something. */
    private void count(Rule rule, boolean changed) {
        if (changed) {
            uses.merge(rule.name(), 1, Integer::sum);
        }
    }

    /** Applies a rule for texts to every text in a JSON body. */
    private static JsonNode replaceTexts(Rule rule, JsonNode body) {
        return JsonPlace.of("/**").change(body, node -> node.isString()
                ? StringNode.valueOf(rule.text().matcher(node.asString()).replaceAll(rule.replace())) : node);
    }

    /** Applies the action of a rule to one place. A place without a value stays, so that a lost value is seen. */
    private static JsonNode apply(Rule.Action action, JsonNode node) {
        if (action == Rule.Action.IGNORE_VALUE) {
            return node.isNull() ? node : StringNode.valueOf(IGNORED);
        }
        if (!(node instanceof ArrayNode array)) {
            return node;
        }
        ArrayNode sorted = array.arrayNode();
        array.valueStream().sorted(Comparator.comparing(JsonNode::toString)).forEach(sorted::add);
        return sorted;
    }

    /** Compares two JSON values and goes on inside objects and lists. */
    private static void compareJson(String place, JsonNode expected, JsonNode actual, List<Difference> differences) {
        if (expected.isObject() && actual.isObject()) {
            Set<String> names = new TreeSet<>((Collection<String>) expected.propertyNames());
            names.addAll(actual.propertyNames());
            names.forEach(name ->
                    compareJson(place + "/" + name, expected.path(name), actual.path(name), differences));
        } else if (expected.isArray() && actual.isArray()) {
            for (int i = 0; i < Math.max(expected.size(), actual.size()); i++) {
                compareJson(place + "/" + i, expected.path(i), actual.path(i), differences);
            }
        } else if (!same(expected, actual)) {
            differences.add(Difference.of("body " + (place.isEmpty() ? "/" : place), describe(expected), describe(actual)));
        }
    }

    /** Says whether two simple values are the same. Numbers are compared by value. */
    private static boolean same(JsonNode expected, JsonNode actual) {
        if (expected.isNumber() && actual.isNumber()) {
            return expected.decimalValue().compareTo(actual.decimalValue()) == 0;
        }
        return expected.equals(actual);
    }

    /** Returns a value as JSON, or nothing when it is not there. */
    private static String describe(JsonNode node) {
        return node.isMissingNode() ? null : node.toString();
    }

    /** Compares two texts and reports the first line that is not the same. */
    private static void compareText(String expected, String actual, List<Difference> differences) {
        if (expected.equals(actual)) {
            return;
        }
        String[] before = expected.split("\n", -1);
        String[] after = actual.split("\n", -1);
        int line = 0;
        while (line < Math.min(before.length, after.length) && before[line].equals(after[line])) {
            line++;
        }
        differences.add(Difference.of("body line " + (line + 1), line < before.length ? before[line] : null,
                line < after.length ? after[line] : null));
    }

    /** Describes a body that cannot be compared as text. */
    private static String describeBytes(Answer answer) {
        return answer.body().bytes().length + " bytes, " + (answer.body().text() == null ? "not UTF-8" : "UTF-8");
    }
}
