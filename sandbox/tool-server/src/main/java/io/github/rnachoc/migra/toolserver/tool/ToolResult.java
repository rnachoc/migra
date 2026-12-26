package io.github.rnachoc.migra.toolserver.tool;

/**
 * @param isError the call was refused or could not be done. A build with failed tests is not an error.
 * @author Ignacio Rodriguez Caro
 */
public record ToolResult(String text, boolean isError) {}
