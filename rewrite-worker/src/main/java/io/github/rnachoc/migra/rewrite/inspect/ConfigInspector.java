package io.github.rnachoc.migra.rewrite.inspect;

import io.github.rnachoc.migra.rewrite.config.ConfigFile;
import io.github.rnachoc.migra.rewrite.config.ConfigReader;
import io.github.rnachoc.migra.rewrite.finding.Finding;
import io.github.rnachoc.migra.rewrite.finding.FindingKind;
import io.github.rnachoc.migra.rewrite.jdk.JdkReleases;
import io.github.rnachoc.migra.rewrite.project.AppModule;
import io.github.rnachoc.migra.rewrite.report.Skipped;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

/**
 * Looks at the configuration files of a module: what they are and which classes they name.
 *
 * @author Ignacio Rodriguez Caro
 */
final class ConfigInspector {

    private final Set<String> appClasses;
    private final LibraryIndex libraries;
    private final JdkReleases jdk;
    private final List<ConfigFile> files = new ArrayList<>();
    private final Set<Finding> findings = new TreeSet<>();
    private final List<Skipped> skipped = new ArrayList<>();

    /** Creates an inspector. It needs the names of all classes of the application, of every module. */
    ConfigInspector(Set<String> appClasses, LibraryIndex libraries, JdkReleases jdk) {
        this.appClasses = appClasses;
        this.libraries = libraries;
        this.jdk = jdk;
    }

    /** Reads the main and the test part of a module. */
    void inspect(AppModule module) {
        module.configuration().main().forEach(directory -> inspect(module, false, directory));
        module.configuration().test().forEach(directory -> inspect(module, true, directory));
        module.configuration().unread().forEach(directory -> skipped.add(new Skipped(module.path() + ": " + directory,
                "resource directory outside the application, or that holds the whole module")));
    }

    /** Reads one directory. */
    private void inspect(AppModule module, boolean test, Path directory) {
        ConfigReader.Scan scan = new ConfigReader().read(directory);
        scan.tooLarge().forEach(file -> skipped.add(new Skipped(module.relative(file), "larger than 1 MiB")));
        scan.links().forEach(file -> skipped.add(new Skipped(module.relative(file), "symbolic link")));
        scan.files().forEach(file -> inspect(module, test, file));
    }

    /** Adds one file and the names in it that a step breaks. */
    private void inspect(AppModule module, boolean test, ConfigReader.ScannedFile file) {
        String path = module.relative(file.path());
        Set<String> libraryClasses = new TreeSet<>();
        int ownClasses = 0;
        for (ConfigReader.NameUse use : file.names()) {
            if (appClasses.contains(use.name())) {
                ownClasses++;
            } else if (libraries.anyProvides(use.name())) {
                libraryClasses.add(use.name());
            }
            NameRules.stepOf(use.name(), module, test, libraries, jdk).ifPresent(step -> findings.add(
                    Finding.of(FindingKind.NAME_IN_TEXT, module.path(), test, path, use.line(), use.name(), step)));
        }
        boolean xml = path.endsWith(".xml");
        if (xml || ownClasses > 0 || !libraryClasses.isEmpty()) {
            files.add(new ConfigFile(module.path(), test, path, file.kind(), file.version(), file.namespaces(),
                    List.copyOf(libraryClasses), ownClasses));
        }
    }

    /** Returns the files, in the order they were read. */
    List<ConfigFile> files() {
        return List.copyOf(files);
    }

    /** Returns the names that a step breaks, ordered. */
    List<Finding> findings() {
        return List.copyOf(findings);
    }

    /** Returns the files that were not read. */
    List<Skipped> skipped() {
        return List.copyOf(skipped);
    }
}
