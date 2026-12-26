package io.github.rnachoc.migra.toolserver.tool;

import java.util.List;
import java.util.function.Function;

/**
 * One tool of the agent.
 *
 * @author Ignacio Rodriguez Caro
 */
public record Tool(String name, String description, List<Parameter> parameters, Function<Arguments, String> action) {}
