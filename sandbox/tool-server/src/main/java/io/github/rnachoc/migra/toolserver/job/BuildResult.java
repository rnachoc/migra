package io.github.rnachoc.migra.toolserver.job;

import java.nio.file.Path;

/**
 * A finished run in the sandbox.
 *
 * @param exitCode of Maven, or of the limit that stopped it (sandbox/run.sh)
 * @param log what the run printed. The code under test can write anything there.
 * @param directory the copy of the workspace that was built, with the test reports in it
 * @author Ignacio Rodriguez Caro
 */
public record BuildResult(int exitCode, long seconds, Path log, Path directory) {}
