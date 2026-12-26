package io.github.rnachoc.migra.rewrite;

/**
 * The analysis cannot go on, for a reason a person can act on.
 *
 * @author Ignacio Rodriguez Caro
 */
public final class AnalysisException extends RuntimeException {

    /** Creates it with the reason. */
    public AnalysisException(String message) {
        super(message);
    }

    /** Creates it with the reason and the error behind it. */
    public AnalysisException(String message, Throwable cause) {
        super(message, cause);
    }
}
