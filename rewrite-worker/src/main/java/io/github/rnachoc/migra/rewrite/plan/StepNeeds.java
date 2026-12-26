package io.github.rnachoc.migra.rewrite.plan;

import io.github.rnachoc.migra.rewrite.finding.Finding;
import io.github.rnachoc.migra.rewrite.finding.PackageUse;
import io.github.rnachoc.migra.rewrite.report.Inventory;
import io.github.rnachoc.migra.rewrite.report.Library;
import io.github.rnachoc.migra.rewrite.report.ModuleReport;
import java.util.List;
import java.util.Map;
import java.util.SortedSet;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Predicate;

/**
 * Decides which steps an application needs.
 *
 * @author Ignacio Rodriguez Caro
 */
final class StepNeeds {

    /**
     * The answer for one step.
     *
     * @param modules modules it is expected to change. Empty when it is not needed.
     */
    record Need(boolean needed, String reason, SortedSet<String> modules) {
    }

    /**
     * The oldest version of each build plugin that works up to Java 25. Sources: the compiler plugin has the release
     * option from 3.6, Surefire and Failsafe run JUnit 5 from 2.22.0, the WAR plugin has no XStream, which opens JDK
     * classes, from 3.3.0 (MWAR-397), and JaCoCo supports Java 25 from 0.8.14.
     */
    private static final Map<String, String> OLDEST_PLUGINS = new TreeMap<>(Map.of(
            "org.apache.maven.plugins:maven-compiler-plugin", "3.6.0",
            "org.apache.maven.plugins:maven-surefire-plugin", "2.22.0",
            "org.apache.maven.plugins:maven-failsafe-plugin", "2.22.0",
            "org.apache.maven.plugins:maven-war-plugin", "3.3.0",
            "org.jacoco:jacoco-maven-plugin", "0.8.14"));

    private final Inventory inventory;

    /** Creates it for the inventory of one application. */
    StepNeeds(Inventory inventory) {
        this.inventory = inventory;
    }

    /** Says whether the application needs a step. */
    Need of(Step step) {
        return switch (step) {
            case BUILD_PLUGINS -> buildPlugins();
            case LOG4J_2 -> replacedLibrary(step, "log4j:log4j");
            case COMMONS_LANG_3 -> replacedLibrary(step, "commons-lang:commons-lang");
            case JAVA_TIME -> replacedLibrary(step, "joda-time:joda-time");
            case JUNIT_5 -> replacedLibrary(step, "junit:junit");
            case SPRING_5_3 -> spring();
            case BOOT_2_7 -> boot("2.7");
            case BOOT_3_5 -> boot("3.5");
            case BOOT_4_0 -> boot("4.0");
            case BOOT_4_2 -> boot("4.2");
            case JAVA_11, JAVA_17, JAVA_25 -> java(step.java());
        };
    }

    /** Needed when a plugin of the build is older than the first version that works. */
    private Need buildPlugins() {
        SortedSet<String> modules = new TreeSet<>();
        SortedSet<String> old = new TreeSet<>();
        for (ModuleReport module : inventory.modules()) {
            OLDEST_PLUGINS.forEach((plugin, oldest) -> {
                String version = module.plugins().get(plugin);
                if (version != null && Versions.older(version, oldest)) {
                    modules.add(module.path());
                    old.add(plugin.substring(plugin.indexOf(':') + 1) + " " + version + " is older than " + oldest);
                }
            });
        }
        return old.isEmpty() ? no("every build plugin with a known limit is new enough")
                : new Need(true, String.join(", ", old), modules);
    }

    /** Needed when a module declares the old library, or when code or configuration names it. */
    private Need replacedLibrary(Step step, String key) {
        SortedSet<String> modules = new TreeSet<>();
        libraries(library -> library.artifact().key().equals(key)).forEach(library ->
                modules.addAll(library.declaredIn()));
        inventory.packages().stream().filter(use -> use.step() == step).map(PackageUse::module).forEach(modules::add);
        inventory.findings().stream().filter(finding -> finding.step() == step).map(Finding::module)
                .forEach(modules::add);
        return modules.isEmpty() ? no("no module declares or uses " + key)
                : new Need(true, "the application uses " + key, modules);
    }

    /** Needed when a Spring Framework library is older than 5.3. */
    private Need spring() {
        List<Library> old = libraries(library -> "org.springframework".equals(library.artifact().groupId())
                && Versions.older(library.artifact().version(), "5.3"));
        return old.isEmpty() ? no("no Spring Framework library is older than 5.3")
                : new Need(true, "Spring Framework " + old.getFirst().artifact().version(), modulesWithCode());
    }

    /** Needed when the application does not use Spring Boot, or an older version of it. */
    private Need boot(String version) {
        List<Library> boot = libraries(library ->
                "org.springframework.boot:spring-boot".equals(library.artifact().key()));
        if (boot.isEmpty()) {
            return new Need(true, "not a Spring Boot application yet", modulesWithCode());
        }
        String current = boot.getFirst().artifact().version();
        return Versions.older(current, version) ? new Need(true, "Spring Boot " + current, modulesWithCode())
                : no("Spring Boot " + current);
    }

    /** Needed when a module is compiled for an older Java. */
    private Need java(int release) {
        SortedSet<String> modules = new TreeSet<>();
        inventory.modules().stream().filter(module -> module.java() != null && module.java() < release)
                .forEach(module -> modules.add(module.path()));
        return modules.isEmpty() ? no("compiled for Java " + inventory.java())
                : new Need(true, "compiled for Java " + inventory.java(), modules);
    }

    /** Returns the libraries that match, ordered. */
    private List<Library> libraries(Predicate<Library> filter) {
        return inventory.libraries().stream().filter(filter).toList();
    }

    /** Returns the modules with compiled classes. */
    private SortedSet<String> modulesWithCode() {
        SortedSet<String> modules = new TreeSet<>();
        inventory.modules().stream().filter(module -> module.java() != null).map(ModuleReport::path)
                .forEach(modules::add);
        return modules;
    }

    /** Returns the answer for a step that is not needed. */
    private static Need no(String reason) {
        return new Need(false, reason, new TreeSet<>());
    }
}
