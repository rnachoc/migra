package io.github.rnachoc.migra.rewrite.report;

import io.github.rnachoc.migra.rewrite.bytecode.ClassFacts;
import io.github.rnachoc.migra.rewrite.config.ConfigFile;
import io.github.rnachoc.migra.rewrite.cve.Advisories;
import io.github.rnachoc.migra.rewrite.finding.Finding;
import io.github.rnachoc.migra.rewrite.finding.PackageUse;
import io.github.rnachoc.migra.rewrite.project.AppModule;
import io.github.rnachoc.migra.rewrite.project.Coordinates;
import io.github.rnachoc.migra.rewrite.project.Dependency;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Function;
import java.util.stream.Stream;

/**
 * Puts the parts of an inventory together, in one fixed order.
 *
 * @author Ignacio Rodriguez Caro
 */
public final class InventoryBuilder {

    private static final int SCHEMA = 1;
    /** From the widest to the narrowest. */
    private static final List<String> SCOPES = List.of("compile", "runtime", "provided", "system", "test");

    /** A module with its compiled classes. */
    private record Built(AppModule module, List<ClassFacts> main, List<ClassFacts> test) {
    }

    /** What the trees say about one library, collected from all modules. */
    private static final class Uses {
        private final TreeSet<String> scopes = new TreeSet<>(Comparator.comparingInt(SCOPES::indexOf));
        private final TreeSet<String> usedIn = new TreeSet<>();
        private final TreeSet<String> declaredIn = new TreeSet<>();
        private final TreeSet<String> broughtBy = new TreeSet<>();
    }

    private final Function<AppModule, List<Dependency>> librariesOf;
    private final Function<Coordinates, List<String>> javaEePackagesOf;
    private final List<Built> modules = new ArrayList<>();

    /**
     * Creates a builder.
     *
     * @param librariesOf      gives the dependencies of a module that are not modules themselves
     * @param javaEePackagesOf gives the packages of a library that move to {@code jakarta}
     */
    public InventoryBuilder(Function<AppModule, List<Dependency>> librariesOf,
                            Function<Coordinates, List<String>> javaEePackagesOf) {
        this.librariesOf = librariesOf;
        this.javaEePackagesOf = javaEePackagesOf;
    }

    /** Adds a module with the classes of its main code and of its tests. */
    public void module(AppModule module, List<ClassFacts> main, List<ClassFacts> test) {
        modules.add(new Built(module, main, test));
    }

    /** Returns the inventory. */
    public Inventory build(List<PackageUse> packages, List<Finding> findings, List<ConfigFile> configFiles,
                           Advisories advisories, List<Skipped> skipped) {
        List<PackageUse> sortedPackages = packages.stream().sorted(Comparator.comparing(PackageUse::packageName)
                .thenComparing(PackageUse::module).thenComparing(PackageUse::test)).toList();
        List<Finding> sortedFindings = findings.stream().distinct().sorted().toList();
        List<ModuleReport> reports = modules.stream()
                .map(built -> report(built, sortedFindings, sortedPackages)).toList();
        int java = reports.stream().map(ModuleReport::java).filter(Objects::nonNull)
                .min(Comparator.naturalOrder()).orElseThrow();
        return new Inventory(SCHEMA, java, reports, sortedPackages, sortedFindings,
                configFiles.stream().sorted(Comparator.comparing(ConfigFile::file)).toList(),
                libraries(advisories), advisories,
                skipped.stream().distinct().sorted(Comparator.comparing(Skipped::what)).toList());
    }

    /** Describes one module. */
    private static ModuleReport report(Built built, List<Finding> findings, List<PackageUse> packages) {
        AppModule module = built.module();
        Integer java = Stream.concat(built.main().stream(), built.test().stream()).map(ClassFacts::javaVersion)
                .max(Comparator.naturalOrder()).orElse(null);
        return new ModuleReport(module.path(), module.key(), module.packaging(), java, built.main().size(),
                built.test().size(), module.plugins(), Risk.of(module.path(), findings, packages));
    }

    /** Joins the dependency trees of all modules into one list of libraries. */
    private List<Library> libraries(Advisories advisories) {
        Map<Coordinates, Uses> found = new TreeMap<>();
        for (Built built : modules) {
            for (Dependency dependency : librariesOf.apply(built.module())) {
                Uses uses = found.computeIfAbsent(dependency.coordinates(), _ -> new Uses());
                uses.scopes.add(dependency.scope());
                uses.usedIn.add(built.module().path());
                if (dependency.direct()) {
                    uses.declaredIn.add(built.module().path());
                } else {
                    uses.broughtBy.add(dependency.parent().toString());
                }
            }
        }
        List<Library> libraries = new ArrayList<>();
        found.forEach((artifact, uses) -> libraries.add(new Library(artifact, uses.scopes.first(),
                List.copyOf(uses.usedIn), List.copyOf(uses.declaredIn), List.copyOf(uses.broughtBy),
                javaEePackagesOf.apply(artifact), advisoriesOf(artifact, advisories))));
        return libraries;
    }

    /** Returns the ids of the vulnerabilities of one library. */
    private static List<String> advisoriesOf(Coordinates artifact, Advisories advisories) {
        String name = artifact.key() + ":" + artifact.version();
        return advisories.list().stream().filter(advisory -> advisory.libraries().contains(name))
                .map(Advisories.Advisory::id).toList();
    }
}
