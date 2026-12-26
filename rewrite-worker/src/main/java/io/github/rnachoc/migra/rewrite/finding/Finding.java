package io.github.rnachoc.migra.rewrite.finding;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.github.rnachoc.migra.rewrite.plan.Step;
import java.util.Comparator;

/**
 * One place of the application that a step of the migration has to look at. It has names and line numbers, and no source
 * code.
 *
 * @param module  path of the module
 * @param test    whether it is in test code
 * @param line    line in the file, or {@code null} when the class file does not say it
 * @param subject the class, the member or the package it is about
 * @param step    the step that has to handle it
 * @author Ignacio Rodriguez Caro
 */
public record Finding(FindingKind kind, SeenBy seenBy, String module, boolean test, String file,
                      @JsonInclude(JsonInclude.Include.NON_NULL) Integer line, String subject, Step step)
        implements Comparable<Finding> {

    private static final Comparator<Finding> ORDER = Comparator.comparing(Finding::kind)
            .thenComparing(Finding::file)
            .thenComparing(finding -> finding.line() == null ? 0 : finding.line())
            .thenComparing(Finding::subject)
            .thenComparing(Finding::step);

    /** Creates a finding. A line of 0 means that it is not known. */
    public static Finding of(FindingKind kind, String module, boolean test, String file, int line, String subject,
                             Step step) {
        return new Finding(kind, kind.seenBy(), module, test, file, line > 0 ? line : null, subject, step);
    }

    /** Orders by kind and then by place, so that two runs give the same report. */
    @Override
    public int compareTo(Finding other) {
        return ORDER.compare(this, other);
    }
}
