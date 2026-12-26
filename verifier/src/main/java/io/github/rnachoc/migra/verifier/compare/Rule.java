package io.github.rnachoc.migra.verifier.compare;

import io.github.rnachoc.migra.verifier.VerifierException;
import io.github.rnachoc.migra.verifier.traffic.Request;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

/**
 * One normalization rule: a part of the answers that is allowed to be different, and why.
 *
 * @param name    short name, for the report
 * @param why     the reason a person had
 * @param request pattern for {@code METHOD path}, or {@code null} for every request
 * @param status  status that the legacy application answered, or {@code null} for any
 * @param json    place in a JSON answer, such as {@code /page/created}, or {@code null}
 * @param action  what to do with that place
 * @param text    pattern for a part of a text, or {@code null}
 * @param replace what goes in the place of that part
 * @author Ignacio Rodriguez Caro
 */
record Rule(String name, String why, Pattern request, Integer status, JsonPlace json, Action action, Pattern text,
            String replace) {

    /** What a rule does. */
    enum Action {
        /** Any value is good, but it has to be there. */
        IGNORE_VALUE,
        /** The order of a list does not count. */
        IGNORE_ORDER,
        /** The whole body does not count when the one of the legacy application has a text, nor do its type and cache. */
        IGNORE_BODY
    }

    /** Checks and creates a rule from the texts in the file. */
    static Rule of(String name, String why, String request, Integer status, String json, String action, String text,
                   String replace) {
        if (name == null || why == null || why.isBlank()) {
            throw new VerifierException("a rule needs a name and a reason (why)");
        }
        Action what = action == null ? null : action(name, action);
        boolean aboutJson = what == Action.IGNORE_VALUE || what == Action.IGNORE_ORDER;
        if ((json == null) == (text == null) || (json != null) != aboutJson || (action == null) != (replace != null)) {
            throw new VerifierException("the rule " + name + " needs json with ignore-value or ignore-order, text with"
                    + " ignore-body, or text with replace");
        }
        return new Rule(name, why, pattern(name, request), status, json == null ? null : JsonPlace.of(json), what,
                pattern(name, text), replace);
    }

    /** Returns an action by its name in the file. */
    private static Action action(String rule, String name) {
        return switch (name) {
            case "ignore-value" -> Action.IGNORE_VALUE;
            case "ignore-order" -> Action.IGNORE_ORDER;
            case "ignore-body" -> Action.IGNORE_BODY;
            default -> throw new VerifierException("the rule " + rule + " has an unknown action: " + name);
        };
    }

    /** Compiles a pattern, or says which rule has a wrong one. */
    private static Pattern pattern(String rule, String regex) {
        try {
            return regex == null ? null : Pattern.compile(regex);
        } catch (PatternSyntaxException e) {
            throw new VerifierException("the rule " + rule + " has a wrong pattern: " + e.getDescription(), e);
        }
    }

    /** Says whether the rule is for a request that got a status from the legacy application. */
    boolean isFor(Request sent, int legacyStatus) {
        return (status == null || status == legacyStatus)
                && (request == null || request.matcher(sent.method() + " " + sent.path()).matches());
    }
}
