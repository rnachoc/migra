package io.github.rnachoc.migra.rewrite.inspect;

import io.github.rnachoc.migra.rewrite.AnalysisException;
import io.github.rnachoc.migra.rewrite.bytecode.ClassFacts;
import io.github.rnachoc.migra.rewrite.bytecode.ClassFileReader;
import io.github.rnachoc.migra.rewrite.cve.Advisories;
import io.github.rnachoc.migra.rewrite.finding.Finding;
import io.github.rnachoc.migra.rewrite.finding.PackageUse;
import io.github.rnachoc.migra.rewrite.jdk.JdkReleases;
import io.github.rnachoc.migra.rewrite.project.AppModule;
import io.github.rnachoc.migra.rewrite.report.Inventory;
import io.github.rnachoc.migra.rewrite.report.InventoryBuilder;
import io.github.rnachoc.migra.rewrite.report.Skipped;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

/**
 * Makes the inventory of an application that is already built.
 *
 * @author Ignacio Rodriguez Caro
 */
public final class Analyzer {

    /** The compiled classes of one module. */
    private record ModuleClasses(AppModule module, List<ClassFacts> main, List<ClassFacts> test) {
    }

    private final Path repository;
    private final JdkReleases jdk = new JdkReleases();

    /** Creates an analyzer that finds the libraries in the Maven repository of the build. */
    public Analyzer(Path repository) {
        this.repository = repository;
    }

    /** Looks at every module and joins what it finds with the report on known vulnerabilities. */
    public Inventory analyze(List<AppModule> modules, Advisories advisories) {
        ClassFileReader reader = new ClassFileReader();
        List<ModuleClasses> compiled = modules.stream().map(module -> new ModuleClasses(module,
                reader.readDirectory(module.classes()), reader.readDirectory(module.testClasses()))).toList();
        if (compiled.stream().allMatch(module -> module.main().isEmpty() && module.test().isEmpty())) {
            throw new AnalysisException("the application has no compiled classes: build it first");
        }
        Set<String> appClasses = new TreeSet<>();
        compiled.forEach(module -> {
            module.main().forEach(facts -> appClasses.add(facts.name()));
            module.test().forEach(facts -> appClasses.add(facts.name()));
        });
        List<Skipped> skipped = new ArrayList<>();
        LibraryIndex libraries = new LibraryIndex(repository, modules, skipped);
        ConfigInspector config = new ConfigInspector(appClasses, libraries, jdk);
        List<Finding> findings = new ArrayList<>();
        List<PackageUse> packages = new ArrayList<>();
        InventoryBuilder inventory = new InventoryBuilder(libraries::libraries, libraries::javaEePackages);
        for (ModuleClasses module : compiled) {
            for (boolean test : new boolean[] {false, true}) {
                CodeInspector code = new CodeInspector(module.module(), test,
                        test ? module.test() : module.main(), libraries, jdk);
                findings.addAll(code.findings());
                skipped.addAll(code.skipped());
                packages.addAll(code.packages());
            }
            config.inspect(module.module());
            inventory.module(module.module(), module.main(), module.test());
        }
        findings.addAll(config.findings());
        skipped.addAll(config.skipped());
        return inventory.build(packages, findings, config.files(), advisories, skipped);
    }
}
