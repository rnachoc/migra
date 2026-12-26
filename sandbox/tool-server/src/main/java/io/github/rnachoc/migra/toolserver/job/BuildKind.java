package io.github.rnachoc.migra.toolserver.job;

/**
 * What sandbox/job-runner.sh can run. The Maven command of each one is there, not here.
 *
 * @author Ignacio Rodriguez Caro
 */
public enum BuildKind {
    RUN_BUILD("run_build"),
    RUN_TESTS("run_tests");

    private final String id;

    /** Creates a kind with the name that the request file uses. */
    BuildKind(String id) {
        this.id = id;
    }

    /** Returns the name for the request file. */
    String id() {
        return id;
    }
}
