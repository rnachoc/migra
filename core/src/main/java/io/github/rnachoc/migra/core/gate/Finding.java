package io.github.rnachoc.migra.core.gate;

/**
 * A rule that does not hold.
 *
 * @param rule     name of the rule
 * @param severity what it leads to
 * @param measured true if the fact breaks the limit, false if nobody measured the fact or its limit
 * @param actual   the fact, or null
 * @param limit    the limit, or null
 * @param hint     what to do about it
 * @author Ignacio Rodriguez Caro
 */
public record Finding(String rule, Severity severity, boolean measured, Long actual, Long limit, String hint) {
}
