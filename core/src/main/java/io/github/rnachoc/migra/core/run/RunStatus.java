package io.github.rnachoc.migra.core.run;

/**
 * Where a run is.
 *
 * @author Ignacio Rodriguez Caro
 */
public enum RunStatus {
    /** Its steps are on their way. */
    RUNNING,
    /** Every step has a result. It says nothing about how good they are. */
    FINISHED,
    /** The run could not start. */
    FAILED
}
