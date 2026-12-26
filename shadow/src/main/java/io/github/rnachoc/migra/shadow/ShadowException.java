package io.github.rnachoc.migra.shadow;

/**
 * The proxy cannot start or cannot go on, for a reason that a person can fix.
 *
 * @author Ignacio Rodriguez Caro
 */
public class ShadowException extends RuntimeException {

    /** Creates it with the reason. */
    public ShadowException(String message) {
        super(message);
    }

    /** Creates it with the reason and the error behind it. */
    public ShadowException(String message, Throwable cause) {
        super(message, cause);
    }
}
