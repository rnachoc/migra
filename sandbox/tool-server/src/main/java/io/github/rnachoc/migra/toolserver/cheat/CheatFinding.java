package io.github.rnachoc.migra.toolserver.cheat;

/**
 * One cheat pattern found in a patch.
 *
 * @param subject the class, method or setting it is about. An identifier, never source code.
 * @param reason what changed, in words the agent can act on
 * @author Ignacio Rodriguez Caro
 */
public record CheatFinding(CheatType type, String path, String subject, String reason) {}
