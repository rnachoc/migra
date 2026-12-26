package io.github.rnachoc.migra.toolserver.job;

/**
 * The build did not run, for a reason that has nothing to do with the code.
 *
 * @author Ignacio Rodriguez Caro
 */
public class BuildServiceException extends RuntimeException {

    /** Creates the exception. The message goes to the server log and never to the agent. */
    public BuildServiceException(String message) {
        super(message);
    }
}
