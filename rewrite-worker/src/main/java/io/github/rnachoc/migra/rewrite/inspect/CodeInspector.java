package io.github.rnachoc.migra.rewrite.inspect;

import io.github.rnachoc.migra.rewrite.AnalysisException;
import io.github.rnachoc.migra.rewrite.bytecode.ClassFacts;
import io.github.rnachoc.migra.rewrite.bytecode.CodeUse;
import io.github.rnachoc.migra.rewrite.config.NamesInText;
import io.github.rnachoc.migra.rewrite.finding.Finding;
import io.github.rnachoc.migra.rewrite.finding.FindingKind;
import io.github.rnachoc.migra.rewrite.finding.MovingPackages;
import io.github.rnachoc.migra.rewrite.finding.PackageUse;
import io.github.rnachoc.migra.rewrite.jdk.JdkBehaviour;
import io.github.rnachoc.migra.rewrite.jdk.JdkReleases;
import io.github.rnachoc.migra.rewrite.jdk.JdkTools;
import io.github.rnachoc.migra.rewrite.plan.Step;
import io.github.rnachoc.migra.rewrite.project.AppModule;
import io.github.rnachoc.migra.rewrite.report.Skipped;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.OptionalInt;
import java.util.Set;
import java.util.TreeSet;

/**
 * Looks for findings in the compiled classes of one part of a module: its main code or its tests.
 *
 * @author Ignacio Rodriguez Caro
 */
final class CodeInspector {

    private static final Set<String> REFLECTION = Set.of("java.lang.reflect.AccessibleObject",
            "java.lang.reflect.Field", "java.lang.reflect.Method", "java.lang.reflect.Constructor");
    private static final Set<String> OPENS_ACCESS = Set.of("setAccessible", "trySetAccessible");

    private final AppModule module;
    private final boolean test;
    private final List<ClassFacts> classes;
    private final LibraryIndex libraries;
    private final JdkReleases jdk;
    private final Set<Finding> findings = new TreeSet<>();
    private final List<Skipped> skipped = new ArrayList<>();

    /** Creates an inspector for the classes of a module, which are its tests or its main code. */
    CodeInspector(AppModule module, boolean test, List<ClassFacts> classes, LibraryIndex libraries, JdkReleases jdk) {
        this.module = module;
        this.test = test;
        this.classes = classes;
        this.libraries = libraries;
        this.jdk = jdk;
    }

    /** Returns every finding, ordered. */
    List<Finding> findings() {
        for (ClassFacts facts : classes) {
            removedClasses(facts);
            for (CodeUse use : facts.uses()) {
                switch (use) {
                    case CodeUse.Member member -> memberUse(facts, member);
                    case CodeUse.Text text -> namesInText(facts, text);
                    case CodeUse.ClassLiteral _ -> { }
                }
            }
            deepReflection(facts);
        }
        jdkTools();
        return List.copyOf(findings);
    }

    /** Returns the packages that a step changes, with the files that use them. */
    List<PackageUse> packages() {
        Map<MovingPackages.Rule, Set<String>> files = new HashMap<>();
        for (ClassFacts facts : classes) {
            for (String type : facts.types()) {
                MovingPackages.ruleFor(type).ifPresent(rule ->
                        files.computeIfAbsent(rule, _ -> new TreeSet<>()).add(file(facts)));
            }
        }
        List<PackageUse> uses = new ArrayList<>();
        files.forEach((rule, names) -> uses.add(new PackageUse(rule.name(), rule.kind(), rule.step(), module.path(),
                test, List.copyOf(names))));
        return uses;
    }

    /** Adds the JDK classes that a later release does not have and that no library brings. */
    private void removedClasses(ClassFacts facts) {
        for (String type : facts.types()) {
            OptionalInt release = jdk.classRemovedIn(type);
            if (release.isPresent() && !libraries.provides(module, test, type)) {
                add(FindingKind.REMOVED_JDK_API, facts, facts.firstLineOf(type), type,
                        Step.forJava(release.getAsInt()));
            }
        }
    }

    /** Adds a call to something that a later release does not have, or that behaves differently there. */
    private void memberUse(ClassFacts facts, CodeUse.Member use) {
        String subject = use.owner() + "." + use.signature();
        if (jdk.legacyHas(use.owner())) {
            jdk.memberRemovedIn(use.owner(), use.signature()).ifPresent(release ->
                    add(FindingKind.REMOVED_JDK_API, facts, use.line(), subject, Step.forJava(release)));
        }
        JdkBehaviour.of(use).ifPresent(kind -> add(kind, facts, use.line(), subject, stepOf(kind)));
    }

    /** Returns the step whose JDK jump brings a change of behavior. The release is the one of its JEP. */
    private static Step stepOf(FindingKind kind) {
        return switch (kind) {
            case LOCALE_DATA -> Step.JAVA_11;
            case SCRIPT_ENGINE, DEEP_REFLECTION -> Step.JAVA_17;
            case DEFAULT_CHARSET -> Step.JAVA_25;
            default -> throw new IllegalArgumentException("not a change of behavior: " + kind);
        };
    }

    /** Adds the names of classes and packages that move and that a string holds. */
    private void namesInText(ClassFacts facts, CodeUse.Text text) {
        for (String name : NamesInText.find(text.value())) {
            NameRules.stepOf(name, module, test, libraries, jdk)
                    .ifPresent(step -> add(FindingKind.NAME_IN_TEXT, facts, text.line(), name, step));
        }
    }

    /**
     * Adds each {@code setAccessible} that may open a JDK class. The class comes from the class literals and the names
     * in the same method. When none of them is of the JDK, the finding says only which method is called: the class can
     * come from another place.
     */
    private void deepReflection(ClassFacts facts) {
        Map<String, List<CodeUse>> methods = new LinkedHashMap<>();
        facts.uses().forEach(use -> methods.computeIfAbsent(use.method(), _ -> new ArrayList<>()).add(use));
        for (List<CodeUse> method : methods.values()) {
            Set<String> targets = new LinkedHashSet<>();
            for (CodeUse use : method) {
                switch (use) {
                    case CodeUse.ClassLiteral literal -> targets.add(literal.type());
                    case CodeUse.Text text when jdk.legacyHas(text.value()) -> targets.add(text.value());
                    default -> { }
                }
            }
            for (CodeUse use : method) {
                if (use instanceof CodeUse.Member call && REFLECTION.contains(call.owner())
                        && OPENS_ACCESS.contains(call.name())) {
                    List<String> jdkTargets = targets.stream().filter(jdk::legacyHas).toList();
                    String subject = jdkTargets.isEmpty() ? call.owner() + "." + call.name()
                            : String.join(", ", jdkTargets);
                    add(FindingKind.DEEP_REFLECTION, facts, call.line(), subject, Step.JAVA_17);
                }
            }
        }
    }

    /** Adds what {@code jdeps} and {@code jdeprscan} report. */
    private void jdkTools() {
        Path directory = test ? module.testClasses() : module.classes();
        if (classes.isEmpty() || !Files.isDirectory(directory)) {
            return;
        }
        JdkTools tools = new JdkTools();
        for (JdkTools.ApiUse use : tools.internalApis(directory)) {
            ClassFacts facts = classNamed(use.user());
            // From the first jump on, the compiler only sees the public API of the release.
            add(FindingKind.INTERNAL_JDK_API, facts, facts.firstLineOf(use.api()), use.api(), Step.JAVA_11);
        }
        List<Path> classpath = new ArrayList<>(libraries.classPath(module));
        if (test) {
            classpath.add(module.classes());
        }
        JdkTools.Deprecations deprecations = tools.deprecatedForRemoval(directory, classpath);
        // A class that left the JDK is not there either, and the findings have it already.
        deprecations.notFound().stream()
                .filter(name -> !jdk.legacyHas(name) && findings.stream().noneMatch(it -> it.subject().equals(name)))
                .forEach(name -> skipped.add(new Skipped(module.path() + ": " + name,
                        "in no library of the module, so jdeprscan could not check it")));
        for (JdkTools.ApiUse use : deprecations.uses()) {
            ClassFacts facts = classNamed(use.user());
            add(FindingKind.DEPRECATED_FOR_REMOVAL, facts, lineOfApi(facts, use.api()), use.api(), Step.JAVA_25);
        }
    }

    /** Returns what could not be checked. It has something only after the findings were asked for. */
    List<Skipped> skipped() {
        return List.copyOf(skipped);
    }

    /** Returns the class that one of the tools names. */
    private ClassFacts classNamed(String name) {
        return classes.stream().filter(facts -> facts.name().equals(name)).findFirst()
                .orElseThrow(() -> new AnalysisException("a JDK tool names a class that was not read: " + name));
    }

    /** Returns the first line that uses a class or a member, which has the form {@code class.member}. */
    private static int lineOfApi(ClassFacts facts, String api) {
        return facts.uses().stream()
                .filter(use -> use instanceof CodeUse.Member member && use.line() > 0
                        && (member.owner() + "." + member.name()).equals(api))
                .mapToInt(CodeUse::line).findFirst().orElseGet(() -> facts.firstLineOf(api));
    }

    /** Adds a finding, unless the module already runs on the release that brings it. */
    private void add(FindingKind kind, ClassFacts facts, int line, String subject, Step step) {
        if (step.java() == 0 || facts.javaVersion() < step.java()) {
            findings.add(Finding.of(kind, module.path(), test, file(facts), line, subject, step));
        }
    }

    /** Returns the source file of a class, or its class file when the source is not where it should be. */
    private String file(ClassFacts facts) {
        String directory = facts.packageName().replace('.', '/');
        Path root = test ? module.testSources() : module.sources();
        if (facts.sourceFile() != null) {
            Path source = root.resolve(directory).resolve(facts.sourceFile()).normalize();
            if (source.startsWith(root) && Files.isRegularFile(source)) {
                return module.relative(source);
            }
        }
        Path compiled = test ? module.testClasses() : module.classes();
        return module.relative(compiled.resolve(facts.name().replace('.', '/') + ".class"));
    }
}
