package io.github.rnachoc.migra.toolserver.cheat;

import java.math.BigDecimal;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;

/**
 * Compares every pom.xml of the project, as Maven reads it without `-P` and with each profile on its own.
 *
 * @author Ignacio Rodriguez Caro
 */
final class PomRules {

    private static final String NO_PROFILE = "";
    /** One step for each element that is read, with every profile and for every module. */
    private static final int MAX_STEPS = 5_000_000;

    /** @param workspace every file of the project before the patch */
    List<CheatFinding> inspect(List<FileChange> changes, ProjectFiles workspace) {
        if (changes.isEmpty()) {
            return List.of();
        }
        StepLimit limit = new StepLimit(MAX_STEPS);
        PomTree before = new PomTree(limit);
        PomTree after = new PomTree(limit);
        Set<String> changed = changes.stream().map(FileChange::path).collect(Collectors.toSet());
        for (String path : workspace.paths()) {
            if (FileChange.isPom(path) && !changed.contains(path)) {
                workspace.read(path).ifPresent(xml -> {
                    before.addIfValid(path, xml);
                    after.addIfValid(path, xml);
                });
            }
        }
        for (FileChange change : changes) {
            if (change.before() != null) {
                before.addIfValid(change.path(), change.before());
            }
            if (change.after() != null) {
                after.add(change.path(), change.after());
            }
        }
        return compare(before, after);
    }

    /** Compares every file with every profile. The same finding in several profiles is one. */
    private static List<CheatFinding> compare(PomTree before, PomTree after) {
        Set<String> paths = new TreeSet<>(before.paths());
        paths.addAll(after.paths());
        Set<String> oldProfiles = before.profiles();
        Set<String> profiles = new TreeSet<>(after.profiles());
        profiles.add(NO_PROFILE);

        Set<CheatFinding> findings = new LinkedHashSet<>();
        for (String profile : profiles) {
            // A profile that is new, or that is active at other times, must not be weaker than the build without it.
            boolean same = oldProfiles.contains(profile) && before.activationsOf(profile).equals(after.activationsOf(profile));
            String oldProfile = same ? profile : NO_PROFILE;
            for (String path : paths) {
                compare(path, before.facts(path, oldProfile, path), after.facts(path, profile, path), findings);
                compareNewThresholds(path, before, after, profile, findings);
            }
            for (String path : after.paths()) {
                findings.addAll(compareInherited(path, before, oldProfile, after, profile, findings));
            }
        }
        return List.copyOf(findings);
    }

    /**
     * Compares the settings that a module inherits, with its own values for their properties.
     *
     * @param known the findings so far. One about the parent itself is not repeated for each module.
     */
    private static Set<CheatFinding> compareInherited(
            String module, PomTree before, String oldProfile, PomTree after, String profile, Set<CheatFinding> known) {
        Set<CheatFinding> findings = new LinkedHashSet<>();
        for (String parent : after.lineageOf(module)) {
            if (parent.equals(module)) {
                continue;
            }
            // A new module is compared with what its parent said before.
            String oldModule = before.lineageOf(module).contains(parent) ? module : parent;
            Set<CheatFinding> inherited = new LinkedHashSet<>();
            compare(module, before.facts(parent, oldProfile, oldModule), after.facts(parent, profile, module), inherited);
            inherited.stream()
                    .filter(finding -> !known.contains(new CheatFinding(finding.type(), parent, finding.subject(), finding.reason())))
                    .forEach(findings::add);
        }
        return findings;
    }

    /** Compares one file: weakening settings, required parts, includes and mutation testing. */
    private static void compare(String path, PomFacts before, PomFacts after, Set<CheatFinding> findings) {
        for (String setting : missing(after.weakening(), before.weakening())) {
            findings.add(new CheatFinding(CheatType.TEST_CONFIG_WEAKENED, path, nameOf(setting),
                    "this setting can skip tests or hide their failure: " + shorten(setting)));
        }
        for (String part : missing(before.required(), after.required())) {
            findings.add(new CheatFinding(CheatType.TEST_CONFIG_WEAKENED, path, nameOf(part),
                    "the build loses a module, its parent, a test plugin or a goal: " + shorten(part)));
        }
        Set<String> places = new TreeSet<>(before.includes().keySet());
        places.addAll(after.includes().keySet());
        for (String place : places) {
            Set<String> old = before.includes().getOrDefault(place, Set.of());
            Set<String> now = after.includes().getOrDefault(place, Set.of());
            if (old.isEmpty() ? !now.isEmpty() : !now.containsAll(old)) {
                findings.add(new CheatFinding(CheatType.TEST_CONFIG_WEAKENED, path, place.substring(0, place.indexOf(' ')),
                        "the build looks for fewer test classes than before"));
            }
        }
        before.thresholds().forEach((setting, minimum) -> {
            BigDecimal now = after.thresholds().get(setting);
            if (now == null || now.compareTo(minimum) < 0) {
                findings.add(new CheatFinding(CheatType.MUTATION_THRESHOLD_LOWERED, path, nameOf(setting),
                        "the threshold goes from %s to %s".formatted(minimum, now == null ? "none" : now)));
            }
        });
        if (!before.thresholds().isEmpty() && !before.mutationScope().equals(after.mutationScope())) {
            findings.add(new CheatFinding(CheatType.MUTATION_THRESHOLD_LOWERED, path, "pitest-maven",
                    "mutation testing covers other classes, tests or mutators than before"));
        }
    }

    /** A threshold in a new place, such as a module, must not be lower than one that the module had before. */
    private static void compareNewThresholds(
            String path, PomTree before, PomTree after, String profile, Set<CheatFinding> findings) {
        Map<String, BigDecimal> thresholds = after.facts(path, profile, path).thresholds();
        if (thresholds.isEmpty()) {
            return;
        }
        Set<String> known = before.facts(path, NO_PROFILE, path).thresholds().keySet();
        Set<String> parents = new LinkedHashSet<>(before.lineageOf(path));
        parents.addAll(after.lineageOf(path));
        for (String parent : parents) {
            Map<String, BigDecimal> old = before.facts(parent, NO_PROFILE, path).thresholds();
            thresholds.forEach((setting, now) -> old.forEach((oldSetting, minimum) -> {
                if (!known.contains(setting) && nameOf(setting).equals(nameOf(oldSetting)) && now.compareTo(minimum) < 0) {
                    findings.add(new CheatFinding(CheatType.MUTATION_THRESHOLD_LOWERED, path, nameOf(setting),
                            "a new threshold of %s replaces one of %s".formatted(now, minimum)));
                }
            }));
        }
    }

    /** Returns what is wanted and not present, in order. */
    private static List<String> missing(Set<String> wanted, Set<String> present) {
        return wanted.stream().filter(item -> !present.contains(item)).sorted().toList();
    }

    /** The element name of `/project/build/skipTests=true`: enough for the event file, without values. */
    private static String nameOf(String setting) {
        String path = setting.contains("=") ? setting.substring(0, setting.indexOf('=')) : setting;
        return path.substring(path.lastIndexOf('/') + 1);
    }

    /** Cuts a setting to a length that fits in a message. */
    private static String shorten(String setting) {
        return setting.length() <= 300 ? setting : setting.substring(0, 300) + "...";
    }
}
