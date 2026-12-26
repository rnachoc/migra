package io.github.rnachoc.migra.verifier.traffic;

/**
 * Sends a request to an application.
 *
 * @author Ignacio Rodriguez Caro
 */
@FunctionalInterface
public interface Sender {

    /** Sends a request and returns the answer, also when there was none. */
    Answer send(Request request);
}
