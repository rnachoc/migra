package io.github.rnachoc.migra.toolserver.patch;

/**
 * One line of a hunk.
 *
 * @param endsWithoutNewline the diff says that the file ends here, without a newline
 * @author Ignacio Rodriguez Caro
 */
record DiffLine(Kind kind, String text, boolean endsWithoutNewline) {

    /** What the diff says about a line: it stays, it goes or it is new. */
    enum Kind {
        CONTEXT, REMOVED, ADDED
    }
}
