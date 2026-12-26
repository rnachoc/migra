package io.github.rnachoc.migra.toolserver.workspace;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.regex.Pattern;

/**
 * The paths that no patch can touch. They are listed in `policy/protected-paths.txt`.
 *
 * @author Ignacio Rodriguez Caro
 */
public final class ProtectedPaths {

    private static final String POLICY = "/policy/protected-paths.txt";

    private final List<Rule> rules;

    /** Keeps the rules in the order of the file. */
    private ProtectedPaths(List<Rule> rules) {
        this.rules = rules;
    }

    /** Reads the rules from the jar. Without them the server does not start. */
    public static ProtectedPaths load() {
        try (InputStream policy = ProtectedPaths.class.getResourceAsStream(POLICY)) {
            if (policy == null) {
                throw new IllegalStateException(POLICY + " is missing");
            }
            List<Rule> rules = new String(policy.readAllBytes(), StandardCharsets.UTF_8).lines()
                    .map(String::strip)
                    .filter(line -> !line.isEmpty() && !line.startsWith("#"))
                    .map(Rule::parse)
                    .toList();
            return new ProtectedPaths(rules);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** Says whether a path is protected. The last rule that matches decides, so an exception goes after its rule. */
    public boolean matches(String path) {
        boolean matches = false;
        for (Rule rule : rules) {
            if (rule.glob().matcher(path).matches()) {
                matches = rule.isProtected();
            }
        }
        return matches;
    }

    /** One line of the policy: a pattern, and whether it protects or makes an exception. */
    private record Rule(Pattern glob, boolean isProtected) {

        /** Reads a line. A `!` at the start makes it an exception. */
        static Rule parse(String line) {
            boolean exception = line.startsWith("!");
            return new Rule(compile(exception ? line.substring(1) : line), !exception);
        }

        /** Turns a glob into a regular expression. `**` crosses directories and `*` does not. */
        private static Pattern compile(String glob) {
            StringBuilder regex = new StringBuilder();
            int position = 0;
            while (position < glob.length()) {
                if (glob.startsWith("**/", position)) {
                    regex.append("(?:.*/)?");
                    position += 3;
                } else if (glob.startsWith("**", position)) {
                    regex.append(".*");
                    position += 2;
                } else if (glob.charAt(position) == '*') {
                    regex.append("[^/]*");
                    position++;
                } else {
                    regex.append(Pattern.quote(String.valueOf(glob.charAt(position))));
                    position++;
                }
            }
            return Pattern.compile(regex.toString(), Pattern.CASE_INSENSITIVE);
        }
    }
}
