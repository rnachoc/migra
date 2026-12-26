package io.github.rnachoc.migra.toolserver.patch;

import java.util.List;

/**
 * The part of a diff that is about one file.
 *
 * @author Ignacio Rodriguez Caro
 */
record FilePatch(String path, Action action, List<Hunk> hunks) {

    /** What happens to the file. */
    enum Action {
        CREATE, CHANGE, DELETE
    }

    /** Returns how many lines are new. */
    int added() {
        return hunks.stream().mapToInt(hunk -> hunk.count(DiffLine.Kind.ADDED)).sum();
    }

    /** Returns how many lines go. */
    int removed() {
        return hunks.stream().mapToInt(hunk -> hunk.count(DiffLine.Kind.REMOVED)).sum();
    }
}
