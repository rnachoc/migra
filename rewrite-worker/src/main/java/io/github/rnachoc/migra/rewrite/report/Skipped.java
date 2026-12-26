package io.github.rnachoc.migra.rewrite.report;

/**
 * Something the analyzer could not look at. A report without this list would look complete when it is not.
 *
 * @author Ignacio Rodriguez Caro
 */
public record Skipped(String what, String reason) {
}
