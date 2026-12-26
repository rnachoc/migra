package io.github.rnachoc.migra.core.console;

/**
 * What the console has to know about this installation.
 *
 * @param forgeUrl address of the account that owns the repositories in the git host, or null if nobody configured it
 * @author Ignacio Rodriguez Caro
 */
record ConsoleSettings(String forgeUrl) {
}
