package io.github.rnachoc.migra.rewrite.project;

import java.nio.file.Path;
import java.util.List;
import java.util.SortedMap;

/**
 * One Maven module of the application, as its effective POM and its dependency tree describe it.
 *
 * @param path      path inside the application, {@code .} for the root
 * @param directory the same place as a real directory
 * @param configuration where its configuration files and pages are
 * @param plugins   version of each build plugin by {@code group:artifact}
 * @author Ignacio Rodriguez Caro
 */
public record AppModule(String path, Path directory, String groupId, String artifactId, String packaging,
                        Path sources, Path testSources, Path classes, Path testClasses,
                        ConfigDirectories configuration,
                        SortedMap<String, String> plugins, List<Dependency> dependencies) {

    /** Returns {@code group:artifact}, which is how other modules depend on this one. */
    public String key() {
        return groupId + ":" + artifactId;
    }

    /** Returns a file as a path inside the application, with forward slashes. */
    public String relative(Path file) {
        return Path.of(path).resolve(directory.relativize(file)).normalize().toString().replace('\\', '/');
    }
}
