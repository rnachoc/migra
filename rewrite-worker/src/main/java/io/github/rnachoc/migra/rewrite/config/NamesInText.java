package io.github.rnachoc.migra.rewrite.config;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Finds names of classes and packages inside text, such as a string constant or a line of a configuration file.
 *
 * @author Ignacio Rodriguez Caro
 */
public final class NamesInText {

    /**
     * At least two parts. What comes before must not make it part of a URL, a path or a longer name. The possessive
     * quantifiers keep the match linear and off the stack, however long the text is.
     */
    private static final Pattern QUALIFIED_NAME =
            Pattern.compile("(?<![\\w$./:@-])([a-z_][\\w$]*+(?:\\.[A-Za-z_$][\\w$]*+)++)");

    /** Not meant to be created. */
    private NamesInText() {
    }

    /**
     * Returns the names in order. A name ends at its class: {@code org.joda.time.DateTime.now} gives
     * {@code org.joda.time.DateTime}. A name without a class part, such as a package or a property, stays whole.
     */
    public static List<String> find(String text) {
        List<String> names = new ArrayList<>();
        Matcher matcher = QUALIFIED_NAME.matcher(text);
        while (matcher.find()) {
            names.add(untilClass(matcher.group(1)));
        }
        return names;
    }

    /** Cuts a name after its first part that starts with a capital letter. */
    private static String untilClass(String name) {
        int start = 0;
        while (start < name.length()) {
            int end = name.indexOf('.', start);
            end = end < 0 ? name.length() : end;
            if (Character.isUpperCase(name.charAt(start))) {
                return name.substring(0, end);
            }
            start = end + 1;
        }
        return name;
    }
}
