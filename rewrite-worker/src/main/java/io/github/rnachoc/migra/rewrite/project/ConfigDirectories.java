package io.github.rnachoc.migra.rewrite.project;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Where a module keeps its configuration files and pages: {@code src/main} and {@code src/test}, and what its POM adds,
 * such as {@code WebContent}.
 *
 * @param main   directories of the application itself, none inside another
 * @param test   directories of its tests, none inside another
 * @param unread directories of the POM that are not read, as the POM writes them
 * @author Ignacio Rodriguez Caro
 */
public record ConfigDirectories(List<Path> main, List<Path> test, List<String> unread) {

    /** Returns the directories without the ones that lie inside another of the list. */
    static List<Path> outermost(List<Path> directories) {
        List<Path> result = new ArrayList<>();
        for (Path directory : directories) {
            if (result.stream().noneMatch(directory::startsWith)) {
                result.removeIf(other -> other.startsWith(directory));
                result.add(directory);
            }
        }
        return List.copyOf(result);
    }
}
