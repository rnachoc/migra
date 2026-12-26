package io.github.rnachoc.migra.verifier.characterize;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.rnachoc.migra.verifier.VerifierException;
import io.github.rnachoc.migra.verifier.characterize.MutationReport.Mutant;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Tests the reading of the report of PIT, the choice of the tests and the two scores.
 *
 * @author Ignacio Rodriguez Caro
 */
class MutationReportTest {

    @TempDir
    private Path directory;

    /** Writes a report and reads it. */
    private MutationReport read(String xml) throws IOException {
        return MutationReport.read(Files.writeString(directory.resolve("mutations.xml"), xml));
    }

    /** Makes a mutant of a class that some test classes kill. */
    private static Mutant mutant(String mutatedClass, String... killers) {
        return new Mutant(mutatedClass, killers.length > 0, Set.of(killers));
    }

    /** Reads reports with a matrix and without it. */
    @Test
    void readsMutants() throws IOException {
        MutationReport report = read("""
                <?xml version="1.0" encoding="UTF-8"?>
                <mutations partial="true">
                <mutation detected='true' status='KILLED'><mutatedClass>a.B</mutatedClass>
                <killingTests>x.OneTest.first(x.OneTest)|x.OneTest.second(x.OneTest)|x.TwoTest.a(x.TwoTest)</killingTests>
                <succeedingTests>x.ThreeTest.a(x.ThreeTest)</succeedingTests></mutation>
                <mutation detected='true' status='TIMED_OUT'><mutatedClass>a.C</mutatedClass><killingTest/></mutation>
                <mutation detected='true' status='KILLED'><mutatedClass>a.C</mutatedClass>
                <killingTest>x.TwoTest.a(x.TwoTest)</killingTest></mutation>
                <mutation detected='false' status='SURVIVED'><mutatedClass>a.C</mutatedClass><killingTests/></mutation>
                </mutations>
                """);

        assertEquals(List.of(new Mutant("a.B", true, Set.of("x.OneTest", "x.TwoTest")), new Mutant("a.C", true, Set.of()),
                new Mutant("a.C", true, Set.of("x.TwoTest")), new Mutant("a.C", false, Set.of())), report.mutants());
        assertEquals(3, report.detected());
    }

    /** Refuses a report that cannot be true. */
    @ParameterizedTest
    @ValueSource(strings = {"<mutations/>", "<mutations><mutation>", "",
        "<mutations><mutation detected='true'><killingTest>no class</killingTest></mutation></mutations>"})
    void refusesAWrongReport(String xml) {
        assertThrows(VerifierException.class, () -> read(xml));
    }

    /** Takes the class that adds most first, and leaves out the ones that add nothing after it. */
    @Test
    void choosesTheTestsThatAddSomething() {
        MutationReport report = new MutationReport(List.of(mutant("a", "Old", "Useless"), mutant("a", "Big", "Small"),
                mutant("a", "Big", "Same"), mutant("a", "Big"), mutant("a", "Small", "Same"), mutant("a")));

        Map<String, Integer> chosen = Selection.choose(report, List.of("Big", "Same", "Small", "Useless", "Idle"));

        assertEquals(List.of(Map.entry("Big", 3), Map.entry("Same", 1)), List.copyOf(chosen.entrySet()));
    }

    /** Counts classes and mutants, and shows the scores by package. */
    @Test
    void makesTheReport() {
        MutationReport before = new MutationReport(List.of(mutant("a.x.A", "Old"), mutant("a.x.B"), mutant("a.y.C")));
        MutationReport after = new MutationReport(List.of(mutant("a.y.C", "New"), mutant("a.x.A", "Old"), mutant("a.x.B")));

        CharacterizationReport report = CharacterizationReport.of(10, 9, 7, 4, 1, before, after);

        assertEquals(List.of(1, 2, 3, 4), List.of(report.doNotCompile(), report.unstable(), report.addNothing(), report.kept()));
        assertEquals(new CharacterizationReport.Score(3, 1, new BigDecimal("33.3")), report.before());
        assertEquals(new CharacterizationReport.Score(3, 2, new BigDecimal("66.7")), report.after());
        assertEquals(Map.of("a.x", new CharacterizationReport.Change(2, 1, 1),
                "a.y", new CharacterizationReport.Change(1, 0, 1)), report.packages());
    }

    /** Refuses to compare the scores of two different applications. */
    @Test
    void refusesOtherMutants() {
        MutationReport one = new MutationReport(List.of(mutant("a.A")));
        MutationReport two = new MutationReport(List.of(mutant("a.A"), mutant("a.A")));

        VerifierException error = assertThrows(VerifierException.class,
                () -> CharacterizationReport.of(1, 1, 1, 1, 0, one, two));
        assertTrue(error.getMessage().contains("same mutants"), error.getMessage());
    }
}
