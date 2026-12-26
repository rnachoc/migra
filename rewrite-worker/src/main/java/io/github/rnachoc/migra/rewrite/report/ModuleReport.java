package io.github.rnachoc.migra.rewrite.report;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.SortedMap;

/**
 * One module of the application in the inventory.
 *
 * @param java        Java release of its class files, or {@code null} when it has none
 * @param mainClasses number of compiled classes, nested ones included
 * @param testClasses the same for its tests. Zero means that nothing in the module checks its behavior.
 * @param plugins     version of each build plugin
 * @author Ignacio Rodriguez Caro
 */
public record ModuleReport(String path, String artifact, String packaging,
                           @JsonInclude(JsonInclude.Include.NON_NULL) Integer java, int mainClasses, int testClasses,
                           SortedMap<String, String> plugins, Risk risk) {
}
