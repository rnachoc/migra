package io.github.rnachoc.migra.toolserver.tool;

import io.github.rnachoc.migra.toolserver.Refusal;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * The arguments of a call, checked against the parameters of the tool.
 *
 * @author Ignacio Rodriguez Caro
 */
public final class Arguments {

    private final Map<String, Object> values;

    /** Keeps values that were checked already. */
    private Arguments(Map<String, Object> values) {
        this.values = values;
    }

    /** Checks the arguments of a call. Refuses unknown, missing and wrong ones. */
    static Arguments check(List<Parameter> parameters, Map<String, Object> sent) {
        Set<String> names = parameters.stream().map(Parameter::name).collect(Collectors.toSet());
        String usage = "The arguments are: " + parameters.stream()
                .map(parameter -> parameter.name() + (parameter.required() ? "" : " (optional)"))
                .collect(Collectors.joining(", ", "", "."));
        if (!names.containsAll(sent.keySet())) {
            throw new Refusal("there is an argument that this tool does not have", usage);
        }
        Map<String, Object> values = new HashMap<>();
        for (Parameter parameter : parameters) {
            Object value = sent.get(parameter.name());
            if (value != null) {
                checkValue(parameter, value);
                values.put(parameter.name(), value);
            } else if (parameter.required()) {
                throw new Refusal("the argument " + parameter.name() + " is missing", usage);
            }
        }
        return new Arguments(values);
    }

    /** Refuses a value of another type, or outside the limits of its parameter. */
    private static void checkValue(Parameter parameter, Object value) {
        boolean valid = switch (parameter.type()) {
            case STRING -> value instanceof String text && text.length() <= parameter.maximum()
                    && !(parameter.required() && text.isEmpty());
            case INTEGER -> value instanceof Integer number && number >= 1 && number <= parameter.maximum();
        };
        if (!valid) {
            throw new Refusal("the argument " + parameter.name() + " is not valid", switch (parameter.type()) {
                case STRING -> "Send a text of up to %d characters.".formatted(parameter.maximum());
                case INTEGER -> "Send a whole number from 1 to %d.".formatted(parameter.maximum());
            });
        }
    }

    /** Returns a text, or an empty one if it was not sent. */
    String text(String name) {
        return (String) values.getOrDefault(name, "");
    }

    /** Returns a number, or the default if it was not sent. */
    int number(String name, int defaultValue) {
        return (Integer) values.getOrDefault(name, defaultValue);
    }
}
