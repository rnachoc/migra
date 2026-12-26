package io.github.rnachoc.migra.toolserver.patch;

import java.util.List;

/**
 * @param oldStart first line in the old file, from 1. For a hunk without old lines, the line it goes after.
 * @author Ignacio Rodriguez Caro
 */
record Hunk(int oldStart, List<DiffLine> lines) {

    /** Returns the lines that the file must have now: those that stay and those that go. */
    List<String> oldLines() {
        return lines.stream().filter(line -> line.kind() != DiffLine.Kind.ADDED).map(DiffLine::text).toList();
    }

    /** Returns how many lines are of this kind. */
    int count(DiffLine.Kind kind) {
        return (int) lines.stream().filter(line -> line.kind() == kind).count();
    }
}
