package io.github.rnachoc.migra.rewrite.finding;

import com.fasterxml.jackson.annotation.JsonValue;
import java.util.Locale;

/**
 * Who notices that a finding was not handled.
 *
 * @author Ignacio Rodriguez Caro
 */
public enum SeenBy {
    /** The build stops. */
    COMPILER,
    /** The code still compiles, and only running it shows the change. */
    TESTS;

    /** Returns the name in the reports. */
    @JsonValue
    public String label() {
        return name().toLowerCase(Locale.ROOT);
    }
}
