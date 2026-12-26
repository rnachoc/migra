package io.github.rnachoc.migra.toolserver.tool;

/**
 * A parameter of a tool. It is the only description of it: the JSON schema and the check both come from here.
 *
 * @param maximum the longest text or the highest number
 * @author Ignacio Rodriguez Caro
 */
public record Parameter(String name, Type type, boolean required, int maximum, String description) {

    /** The JSON types that the tools use. Numbers start at 1. */
    public enum Type {
        STRING, INTEGER
    }

    /** Creates a text parameter that must be sent and cannot be empty. */
    static Parameter text(String name, int maximum, String description) {
        return new Parameter(name, Type.STRING, true, maximum, description);
    }

    /** Creates a text parameter that can be left out. */
    static Parameter optionalText(String name, int maximum, String description) {
        return new Parameter(name, Type.STRING, false, maximum, description);
    }

    /** Creates a number parameter that can be left out. */
    static Parameter optionalNumber(String name, int maximum, String description) {
        return new Parameter(name, Type.INTEGER, false, maximum, description);
    }
}
