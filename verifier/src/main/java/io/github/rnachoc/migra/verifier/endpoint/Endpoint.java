package io.github.rnachoc.migra.verifier.endpoint;

import java.util.List;
import java.util.function.UnaryOperator;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * An operation that the application offers over HTTP, as its code declares it.
 *
 * @param path       path with variables in braces, such as {@code /orders/{id}}
 * @param parameters its path variables and query parameters, in the order of the code
 * @param consumes   type of body it takes, or an empty text for any
 * @param readsBody  whether an argument is the body of the request
 * @author Ignacio Rodriguez Caro
 */
public record Endpoint(String method, String path, List<Parameter> parameters, String consumes, boolean readsBody) {

    /** A variable with its name and maybe an expression, which can have braces of its own. */
    private static final Pattern VARIABLE = Pattern.compile("\\{([^}:]+)(?::(?:[^{}]|\\{[^}]*})*)?}");

    /**
     * A value that the caller gives.
     *
     * @param inPath   whether it is a path variable, and not a query parameter
     * @param type     Java type, such as {@code java.lang.Long}
     * @param required whether the operation refuses a request without it
     * @author Ignacio Rodriguez Caro
     */
    public record Parameter(String name, boolean inPath, String type, boolean required) {
    }

    /** Says whether the path has variables. */
    public boolean hasVariables() {
        return VARIABLE.matcher(path).find();
    }

    /** Returns the path with a text in place of each variable. */
    public String fill(UnaryOperator<String> valueOf) {
        return VARIABLE.matcher(path).replaceAll(match -> Matcher.quoteReplacement(valueOf.apply(match.group(1))));
    }

    /** Says whether a request without its query goes to this operation. */
    public boolean matches(String requestMethod, String requestPath) {
        String regex = VARIABLE.splitAsStream(path).map(Pattern::quote).collect(Collectors.joining("[^/]+"));
        if (path.endsWith("}")) {
            regex += "[^/]+";
        }
        return method.equals(requestMethod) && requestPath.matches(regex);
    }

    /** Returns {@code METHOD path}. */
    public String key() {
        return method + " " + path;
    }
}
