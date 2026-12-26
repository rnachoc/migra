package io.github.rnachoc.migra.rewrite.inspect;

import io.github.rnachoc.migra.rewrite.bytecode.JarReader;
import io.github.rnachoc.migra.rewrite.finding.MovingPackages;
import io.github.rnachoc.migra.rewrite.project.AppModule;
import io.github.rnachoc.migra.rewrite.project.Coordinates;
import io.github.rnachoc.migra.rewrite.project.Dependency;
import io.github.rnachoc.migra.rewrite.report.Skipped;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.stream.Collectors;

/**
 * The jar files of every library of the application, read once from the Maven repository of the build.
 *
 * @author Ignacio Rodriguez Caro
 */
public final class LibraryIndex {

    private final Path repository;
    private final Map<String, AppModule> modules;
    private final Map<Coordinates, JarReader.JarFacts> jars = new TreeMap<>();
    private final List<Skipped> skipped;

    /**
     * Reads the libraries of all modules. What cannot be read is added to a list of the caller.
     *
     * @param repository Maven repository with the files
     */
    public LibraryIndex(Path repository, List<AppModule> modules, List<Skipped> skipped) {
        this.repository = repository;
        this.modules = modules.stream().collect(Collectors.toUnmodifiableMap(AppModule::key, module -> module));
        this.skipped = skipped;
        modules.stream().flatMap(module -> libraries(module).stream()).map(Dependency::coordinates).distinct().sorted()
                .forEach(this::load);
    }

    /** Returns the dependencies of a module that are not modules of the application. */
    public List<Dependency> libraries(AppModule module) {
        return module.dependencies().stream()
                .filter(dependency -> !modules.containsKey(dependency.coordinates().key())).toList();
    }

    /** Says whether a library of a module has a class. Libraries for tests only count for test code. */
    public boolean provides(AppModule module, boolean test, String className) {
        return libraries(module).stream().filter(dependency -> test || !dependency.testOnly())
                .map(dependency -> jars.get(dependency.coordinates()))
                .anyMatch(jar -> jar != null && jar.classes().contains(className));
    }

    /** Says whether any library of the application has a class. */
    public boolean anyProvides(String className) {
        return jars.values().stream().anyMatch(jar -> jar.classes().contains(className));
    }

    /** Returns the jar files and the other modules that a module needs, for the tools of the JDK. */
    public List<Path> classPath(AppModule module) {
        List<Path> path = new ArrayList<>();
        for (Dependency dependency : module.dependencies()) {
            AppModule sibling = modules.get(dependency.coordinates().key());
            if (sibling != null) {
                path.add(sibling.classes());
                path.add(sibling.testClasses());
            } else if (jars.containsKey(dependency.coordinates())) {
                path.add(dependency.coordinates().pathIn(repository));
            }
        }
        return path.stream().distinct().filter(Files::exists).toList();
    }

    /** Returns the packages that move to {@code jakarta} and that the classes of a library use. */
    public List<String> javaEePackages(Coordinates coordinates) {
        JarReader.JarFacts jar = jars.get(coordinates);
        return jar == null ? List.of() : jar.types().stream().map(MovingPackages::javaEePackageOf)
                .flatMap(Optional::stream).distinct().sorted().toList();
    }

    /** Reads one jar file. */
    private void load(Coordinates coordinates) {
        Path file = coordinates.pathIn(repository).normalize();
        if (!file.toString().endsWith(".jar")) {
            skipped.add(new Skipped(coordinates.toString(), "not a jar file"));
            return;
        }
        if (!file.startsWith(repository.normalize()) || !Files.isRegularFile(file)) {
            skipped.add(new Skipped(coordinates.toString(), "not in the Maven repository of the build"));
            return;
        }
        try {
            JarReader.JarFacts jar = new JarReader().read(file);
            jars.put(coordinates, jar);
            if (jar.unreadable() > 0) {
                skipped.add(new Skipped(coordinates.toString(), jar.unreadable() + " classes could not be read"));
            }
        } catch (IOException _) {
            skipped.add(new Skipped(coordinates.toString(), "not a readable jar file"));
        }
    }
}
