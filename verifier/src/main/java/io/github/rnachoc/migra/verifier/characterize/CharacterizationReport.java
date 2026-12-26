package io.github.rnachoc.migra.verifier.characterize;

import io.github.rnachoc.migra.verifier.VerifierException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.TreeMap;

/**
 * What happened to the proposed tests, and the mutation score with and without the kept ones.
 *
 * @param proposed     proposed test classes
 * @param doNotCompile classes that did not compile
 * @param unstable     classes that did not pass in every run
 * @param addNothing   classes that did not raise the score
 * @param kept         classes that are now part of the safety net
 * @param slowTests    test classes of the application that PIT did not use, because of their time
 * @param before       the score with the tests of the application
 * @param after        the score with the kept classes too
 * @param packages     both scores for each package of the application
 * @author Ignacio Rodriguez Caro
 */
public record CharacterizationReport(int proposed, int doNotCompile, int unstable, int addNothing, int kept, int slowTests,
        Score before, Score after, Map<String, Change> packages) {

    /**
     * A mutation score.
     *
     * @param mutants  every mutant
     * @param detected the mutants that the tests noticed
     * @param percent  the detected ones out of all, with one decimal
     * @author Ignacio Rodriguez Caro
     */
    public record Score(long mutants, long detected, BigDecimal percent) {

        /** Calculates a score. */
        static Score of(long mutants, long detected) {
            return new Score(mutants, detected, BigDecimal.valueOf(detected * 100)
                    .divide(BigDecimal.valueOf(mutants), 1, RoundingMode.HALF_UP));
        }
    }

    /**
     * The mutants of a package.
     *
     * @param mutants  every mutant
     * @param before   the ones that the tests of the application notice
     * @param after    the ones that are noticed with the kept classes too
     * @author Ignacio Rodriguez Caro
     */
    public record Change(long mutants, long before, long after) {
    }

    /** Compares two reports of PIT. It fails if they are not about the same mutants. */
    static Map<String, Change> packages(MutationReport before, MutationReport after) {
        Map<String, Long> all = count(before, false);
        if (!all.equals(count(after, false))) {
            throw new VerifierException("the two reports of PIT do not have the same mutants");
        }
        Map<String, Long> first = count(before, true);
        Map<String, Long> second = count(after, true);
        Map<String, Change> packages = new TreeMap<>();
        all.forEach((name, mutants) -> packages.put(name,
                new Change(mutants, first.getOrDefault(name, 0L), second.getOrDefault(name, 0L))));
        return packages;
    }

    /** Counts the mutants of each package, all of them or only the detected ones. */
    private static Map<String, Long> count(MutationReport report, boolean onlyDetected) {
        Function<MutationReport.Mutant, String> packageName =
                mutant -> mutant.mutatedClass().substring(0, Math.max(0, mutant.mutatedClass().lastIndexOf('.')));
        return report.mutants().stream().filter(mutant -> !onlyDetected || mutant.detected())
                .collect(Collectors.groupingBy(packageName, Collectors.counting()));
    }

    /** Makes the report. The numbers of classes have to add up. */
    public static CharacterizationReport of(int proposed, int compiled, int stable, int kept, int slowTests,
            MutationReport before, MutationReport after) {
        return new CharacterizationReport(proposed, proposed - compiled, compiled - stable, stable - kept, kept, slowTests,
                Score.of(before.mutants().size(), before.detected()), Score.of(after.mutants().size(), after.detected()),
                packages(before, after));
    }
}
