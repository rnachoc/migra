package io.github.rnachoc.migra.toolserver.cheat;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Pattern;

/**
 * Compares the Java files of a patch, before and after.
 *
 * @author Ignacio Rodriguez Caro
 */
final class JavaRules {

    private static final Pattern TEST_SOURCES =
            Pattern.compile("(?:.*/)?src/(?:test|it|integration-test|integrationTest|testFixtures)/.*");

    /** For all files of a patch together. An honest patch needs a small part of it. */
    private static final int MAX_STEPS = 5_000_000;

    /** Says whether a path is in a source directory of tests. */
    static boolean isTestSource(String path) {
        return TEST_SOURCES.matcher(path).matches();
    }

    /** @param workspace every file of the project before the patch */
    List<CheatFinding> inspect(List<FileChange> changes, ProjectFiles workspace) {
        StepLimit limit = new StepLimit(MAX_STEPS);
        JavaSourceReader reader = new JavaSourceReader(limit);
        Project before = new Project(workspace, reader, limit);
        Project after = new Project(patched(workspace, changes), reader, limit);
        List<JavaComparison.Side> old = new ArrayList<>();
        List<JavaComparison.Side> now = new ArrayList<>();
        for (FileChange change : changes) {
            old.add(new JavaComparison.Side(before, change.path(), reader.read(change.path(), change.before())));
            now.add(new JavaComparison.Side(after, change.path(), reader.read(change.path(), change.after())));
        }
        old.forEach(side -> before.add(side.path(), side.facts()));
        now.forEach(side -> after.add(side.path(), side.facts()));

        // A test that runs has to keep running. One in an abstract class has to stay a test.
        Set<String> testsAfter = new HashSet<>();
        Set<String> runningAfter = new HashSet<>();
        now.forEach(side -> {
            testsAfter.addAll(testsOf(side, false).keySet());
            runningAfter.addAll(testsOf(side, true).keySet());
        });
        List<CheatFinding> findings = new ArrayList<>();
        for (int i = 0; i < old.size(); i++) {
            Map<String, String> removed = new TreeMap<>(testsOf(old.get(i), false));
            removed.keySet().removeAll(testsAfter);
            Map<String, String> stopped = new TreeMap<>(testsOf(old.get(i), true));
            stopped.keySet().removeAll(runningAfter);
            removed.putAll(stopped);
            findings.addAll(new JavaComparison(old.get(i), now.get(i), List.copyOf(removed.values())).run());
        }
        return findings;
    }

    /** Returns the project after the patch: the same files, without the deleted ones and with the new ones. */
    private static ProjectFiles patched(ProjectFiles workspace, List<FileChange> changes) {
        return new ProjectFiles() {
            /** Lists the files that exist after the patch. */
            @Override
            public Set<String> paths() {
                Set<String> paths = new HashSet<>(workspace.paths());
                changes.stream().filter(change -> change.after() == null).map(FileChange::path).forEach(paths::remove);
                changes.stream().filter(change -> change.after() != null).map(FileChange::path).forEach(paths::add);
                return paths;
            }

            /** Reads a file that the patch does not touch. The others are known already. */
            @Override
            public Optional<String> read(String path) {
                return workspace.read(path);
            }
        };
    }

    /** The tests of a file: a key with source directory, package, class and method, and the name to show. */
    private static Map<String, String> testsOf(JavaComparison.Side side, boolean onlyRunning) {
        String directory = side.path().substring(0, side.path().lastIndexOf('/') + 1);
        String packageName = side.facts().packageName();
        String packageDirectory = packageName.isEmpty() ? "" : packageName.replace('.', '/') + "/";
        String root = directory.endsWith(packageDirectory)
                ? directory.substring(0, directory.length() - packageDirectory.length())
                : directory;
        Map<String, String> tests = new HashMap<>();
        for (ClassFacts type : side.facts().classes()) {
            for (MethodFacts method : side.complete(type).methods()) {
                if (onlyRunning ? method.runs() : method.test()) {
                    String name = type.name() + "#" + method.name();
                    tests.put(root + "|" + packageName + "|" + name, name);
                }
            }
        }
        return tests;
    }
}
