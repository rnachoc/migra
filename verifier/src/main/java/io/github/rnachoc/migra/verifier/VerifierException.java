package io.github.rnachoc.migra.verifier;

/**
 * A check cannot go on. The message is for the person who runs it.
 *
 * @author Ignacio Rodriguez Caro
 */
public final class VerifierException extends RuntimeException {

    /** Creates the exception with the reason. */
    public VerifierException(String message) {
        super(message);
    }

    /** Creates the exception with the reason and the error behind it. */
    public VerifierException(String message, Throwable cause) {
        super(message, cause);
    }
}
