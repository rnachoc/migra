package io.github.rnachoc.migra.rewrite.finding;

import com.fasterxml.jackson.annotation.JsonValue;
import java.util.Locale;

/**
 * What the analyzer looks for in the code and the configuration.
 *
 * @author Ignacio Rodriguez Caro
 */
public enum FindingKind {
    /** A package that a step renames or whose library it replaces, such as {@code javax.persistence}. */
    MOVED_PACKAGE(SeenBy.COMPILER),
    /** A library whose next major versions change what the same code does, by their own migration guides. */
    MAJOR_UPGRADE(SeenBy.TESTS),
    /** A public class or member of the JDK that a later release does not have. */
    REMOVED_JDK_API(SeenBy.COMPILER),
    /** A JDK class that was never public API, such as {@code sun.misc.BASE64Encoder}. */
    INTERNAL_JDK_API(SeenBy.COMPILER),
    /** A JDK API marked for removal. It compiles, and may already fail when it runs. */
    DEPRECATED_FOR_REMOVAL(SeenBy.TESTS),
    /** {@code setAccessible}: from Java 17 it throws an exception for the private members of JDK classes (JEP 403). */
    DEEP_REFLECTION(SeenBy.TESTS),
    /** A script engine looked up by name: the JDK has none from Java 15 (JEP 372). */
    SCRIPT_ENGINE(SeenBy.TESTS),
    /** Text read or written with the platform charset, which is UTF-8 from Java 18 (JEP 400). */
    DEFAULT_CHARSET(SeenBy.TESTS),
    /** Dates or numbers formatted with locale data, which comes from CLDR from Java 9 (JEP 252). */
    LOCALE_DATA(SeenBy.TESTS),
    /** The name of a class or package that moves, inside a string or a configuration file. */
    NAME_IN_TEXT(SeenBy.TESTS);

    private final SeenBy seenBy;

    /** Ties the kind to who notices it. */
    FindingKind(SeenBy seenBy) {
        this.seenBy = seenBy;
    }

    /** Returns who notices that it was not handled. */
    public SeenBy seenBy() {
        return seenBy;
    }

    /** Returns the name in the reports. */
    @JsonValue
    public String label() {
        return name().toLowerCase(Locale.ROOT).replace('_', '-');
    }
}
