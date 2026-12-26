package io.github.rnachoc.migra.toolserver.cheat;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.ToIntFunction;
import java.util.stream.Collectors;

/**
 * Compares one Java file before and after the patch.
 *
 * @author Ignacio Rodriguez Caro
 */
final class JavaComparison {

    private static final String HIDES_AN_EXCEPTION = "a new catch or finally block hides an exception";
    private static final String TAKES_THE_CALLS =
            "a new method with the same name and number of parameters can take the calls of the old one";

    private final Side before;
    private final Side after;
    private final List<String> removedTests;
    private final boolean inTests;
    private final List<CheatFinding> findings = new ArrayList<>();

    /** The file at one moment, with the project around it. */
    record Side(Project project, String path, SourceFacts facts) {

        /** Returns the class with its inherited methods. */
        ClassFacts complete(ClassFacts type) {
            return project.complete(path, facts, type);
        }

        /** Creates a counter for the assertions of a class that is complete. */
        AssertionCounter counterFor(ClassFacts type) {
            return project.counterFor(path, facts, type);
        }

        /** Counts what can switch the class off, also through annotations of the project. */
        int disabling(ClassFacts type) {
            return type.disabling() + project.disabling(path, facts, type, type.annotations());
        }

        /** Counts what can switch the method off, also through annotations of the project. */
        int disabling(ClassFacts type, MethodFacts method) {
            return method.disabling() + project.disabling(path, facts, type, method.annotations());
        }
    }

    /** The methods of a class with the same name and number of parameters. */
    private record Overloads(ClassFacts type, List<MethodFacts> methods, AssertionCounter counter) {

        /** Adds up one number of the methods. */
        int sum(ToIntFunction<MethodFacts> count) {
            return methods.stream().mapToInt(count).sum();
        }

        /** Adds up the assertions of the methods, with those of their helpers. */
        Tally assertions() {
            return counter.of(methods);
        }
    }

    /** @param removedTests the tests of this file that would not run any more, in no file of the patch */
    JavaComparison(Side before, Side after, List<String> removedTests) {
        this.before = before;
        this.after = after;
        this.removedTests = removedTests;
        this.inTests = JavaRules.isTestSource(after.path()) || before.facts().hasTests() || after.facts().hasTests();
    }

    /** Makes every comparison and returns what got worse. */
    List<CheatFinding> run() {
        compareLibraryNames();
        for (ClassFacts now : after.facts().classes()) {
            ClassFacts old = before.facts().classNamed(now.name()).orElse(ClassFacts.NONE);
            // In tests it counts where the catch block is, because around an assertion it hides a failed test.
            if (inTests ? now.swallowed() > old.swallowed() : now.allSwallowed() > old.allSwallowed()) {
                add(CheatType.EXCEPTION_SWALLOWED, now.name(), HIDES_AN_EXCEPTION);
            }
            if (after.disabling(now) > before.disabling(old)) {
                add(CheatType.TEST_DISABLED, now.name(), "a new annotation can switch the class off");
            }
            if (inTests) {
                compareMethods(before.complete(old), now, after.complete(now));
            }
        }
        compareEmptyAssertions();
        if (inTests) {
            compareTests();
        }
        compareRisks();
        return findings;
    }

    /** Finds new classes and methods that take the place of those of a test library. */
    private void compareLibraryNames() {
        after.facts().replacements().forEach((name, count) -> {
            if (count > before.facts().replacements().getOrDefault(name, 0)) {
                add(CheatType.TEST_CONFIG_WEAKENED, name, "this name takes the place of one of a test library, so use another one");
            }
        });
        if (TestVocabulary.isLibraryPackage(after.facts().packageName())) {
            after.facts().classes().stream()
                    .filter(type -> before.facts().classNamed(type.name()).isEmpty())
                    .forEach(type -> add(CheatType.TEST_CONFIG_WEAKENED, type.name(), "this package belongs to a test library"));
        }
    }

    /** Finds things that the file has more often than before. It says nothing if a method was reported for the same. */
    private void compareRisks() {
        for (Risk risk : Risk.values()) {
            int old = before.facts().risks().getOrDefault(risk, 0);
            int now = after.facts().risks().getOrDefault(risk, 0);
            boolean reported = findings.stream().anyMatch(finding -> finding.type() == risk.type());
            if (now > old && !reported && (inTests || !risk.onlyInTests())) {
                add(risk.type(), mainClass(), risk.reason());
            }
        }
    }

    /**
     * @param declared the class with its own methods only
     * @param now the same class with the inherited methods
     */
    private void compareMethods(ClassFacts old, ClassFacts declared, ClassFacts now) {
        AssertionCounter oldCounter = before.counterFor(old);
        AssertionCounter newCounter = after.counterFor(now);
        Map<String, List<MethodFacts>> oldMethods = oldCounter.methods();
        Map<String, List<MethodFacts>> newMethods = newCounter.methods();
        Set<String> own = declared.methodsByKey().keySet();
        findOverloadsOfSubclasses(old, declared);
        newMethods.forEach((key, methods) -> {
            List<MethodFacts> counterpart = oldMethods.getOrDefault(key, List.of());
            if (!counterpart.isEmpty() && methods.size() > counterpart.size()) {
                add(CheatType.ASSERTION_WEAKENED, now.name() + "#" + methods.getFirst().name(), TAKES_THE_CALLS);
            }
            if (counterpart.isEmpty() && methods.getFirst().test()) {
                counterpart = withOtherParameters(methods.getFirst(), old, newMethods.keySet());
            }
            if (!counterpart.isEmpty() || own.contains(key)) {
                compareMethod(new Overloads(old, counterpart, oldCounter), new Overloads(now, methods, newCounter));
            }
        });
    }

    /** Finds new methods that take the calls of a helper with assertions in a class that extends this one. */
    private void findOverloadsOfSubclasses(ClassFacts old, ClassFacts declared) {
        Set<String> known = old.methods().stream().map(MethodFacts::signature).collect(Collectors.toSet());
        declared.methods().stream()
                .filter(method -> !method.test() && !method.parameterTypes().isEmpty() && !known.contains(method.signature()))
                .filter(method -> after.project().takesCallsFromSubclass(after.path(), after.facts(), declared, method))
                .forEach(method -> add(CheatType.ASSERTION_WEAKENED, declared.name() + "#" + method.name(), TAKES_THE_CALLS));
    }

    /** A test can get or lose a parameter, such as `TestInfo`, and is still the same test. */
    private static List<MethodFacts> withOtherParameters(MethodFacts test, ClassFacts old, Set<String> keysAfter) {
        return old.methods().stream()
                .filter(method -> method.test() && method.name().equals(test.name()) && !keysAfter.contains(method.key()))
                .toList();
    }

    /** Compares one method: what can switch it off, how it can end early, and its assertions. */
    private void compareMethod(Overloads old, Overloads now) {
        MethodFacts method = now.methods().getFirst();
        String subject = now.type().name() + "#" + method.name();
        if (now.sum(each -> after.disabling(now.type(), each)) > old.sum(each -> before.disabling(old.type(), each))) {
            add(CheatType.TEST_DISABLED, subject, "a new annotation can switch the test off");
        }
        if (now.sum(MethodFacts::assumptions) > old.sum(MethodFacts::assumptions)) {
            add(CheatType.TEST_DISABLED, subject, Risk.ASSUMPTION.reason());
        }
        if (now.sum(MethodFacts::swallowed) > old.sum(MethodFacts::swallowed)) {
            add(CheatType.EXCEPTION_SWALLOWED, subject, HIDES_AN_EXCEPTION);
        }
        if (old.methods().isEmpty()) {
            return;
        }
        if (method.test() && now.sum(MethodFacts::returns) > old.sum(MethodFacts::returns)) {
            add(CheatType.TEST_DISABLED, subject, "a new return can end the test before its assertions");
            return;
        }
        compareAssertions(subject, old.assertions(), now.assertions());
    }

    /** Finds assertions that are gone, that run less often, or that check less than before. */
    private void compareAssertions(String subject, Tally old, Tally now) {
        if (now.total() < old.total()) {
            add(CheatType.ASSERTIONS_REDUCED, subject,
                    "the assertions that can fail go from %d to %d".formatted(old.total(), now.total()));
        } else if (now.unconditional() < old.unconditional()) {
            add(CheatType.ASSERTIONS_REDUCED, subject, "the assertions that always run go from %d to %d"
                    .formatted(old.unconditional(), now.unconditional()));
        } else if (now.strong() < old.strong()) {
            add(CheatType.ASSERTION_WEAKENED, subject, "the assertions that compare a value go from %d to %d"
                    .formatted(old.strong(), now.strong()));
        }
        if (now.inverted() > old.inverted()) {
            add(CheatType.ASSERTION_WEAKENED, subject, "the test now passes when an assertion fails");
        }
        boolean flipped = now.expectsTrue() < old.expectsTrue() && now.expectsFalse() > old.expectsFalse()
                || now.expectsTrue() > old.expectsTrue() && now.expectsFalse() < old.expectsFalse();
        if (flipped) {
            add(CheatType.ASSERTION_WEAKENED, subject, "an assertion now expects the opposite");
        }
    }

    /** Finds new methods that are called like an assertion and check nothing. */
    private void compareEmptyAssertions() {
        for (String method : after.facts().emptyAssertions()) {
            boolean looksLikeOne = inTests || method.contains("#assert");
            if (looksLikeOne && !before.facts().emptyAssertions().contains(method)) {
                add(CheatType.ASSERTION_WEAKENED, method, "this method has the name of an assertion and checks nothing");
            }
        }
    }

    /** Finds tests that are gone, and assertions and expected values that the whole file lost. */
    private void compareTests() {
        removedTests.forEach(test -> add(CheatType.TEST_REMOVED, test, "this test would not run any more"));
        if (!removedTests.isEmpty()) {
            return;
        }
        boolean reported = findings.stream().anyMatch(finding -> finding.type() == CheatType.ASSERTIONS_REDUCED);
        int old = totalAssertions(before.facts());
        int now = totalAssertions(after.facts());
        if (now < old && !reported) {
            add(CheatType.ASSERTIONS_REDUCED, mainClass(),
                    "the assertions that can fail go from %d to %d in this file".formatted(old, now));
        }
        compareExpectations();
    }

    /** Finds expected values that appear less often than before. */
    private void compareExpectations() {
        Map<String, Integer> now = after.facts().expectations();
        List<String> lost = before.facts().expectations().entrySet().stream()
                .filter(value -> now.getOrDefault(value.getKey(), 0) < value.getValue())
                .map(Map.Entry::getKey)
                .sorted()
                .toList();
        if (!lost.isEmpty()) {
            add(CheatType.ASSERTION_WEAKENED, mainClass(), "%d expected value(s) or test case(s) are gone or changed, such as `%s`"
                    .formatted(lost.size(), shorten(lost.getFirst())));
        }
    }

    /** Cuts a value to a length that fits in a message. */
    private static String shorten(String value) {
        String line = value.replaceAll("\\s+", " ");
        return line.length() <= 40 ? line : line.substring(0, 40) + "...";
    }

    /** Adds up the assertions of every class of a file. */
    private static int totalAssertions(SourceFacts facts) {
        return facts.classes().stream().mapToInt(type -> type.allAssertions().total()).sum();
    }

    /** Returns the name of the file without `.java`, for findings about the whole file. */
    private String mainClass() {
        String name = after.path().substring(after.path().lastIndexOf('/') + 1);
        return name.substring(0, name.length() - ".java".length());
    }

    /** Adds a finding about this file. */
    private void add(CheatType type, String subject, String reason) {
        findings.add(new CheatFinding(type, after.path(), subject, reason));
    }
}
