package io.github.rnachoc.migra.rewrite.plan;

import static org.junit.jupiter.api.Assertions.assertEquals;

import io.github.rnachoc.migra.rewrite.cve.Advisories;
import io.github.rnachoc.migra.rewrite.finding.FindingKind;
import io.github.rnachoc.migra.rewrite.finding.PackageUse;
import io.github.rnachoc.migra.rewrite.finding.SeenBy;
import io.github.rnachoc.migra.rewrite.project.Coordinates;
import io.github.rnachoc.migra.rewrite.report.Inventory;
import io.github.rnachoc.migra.rewrite.report.Library;
import io.github.rnachoc.migra.rewrite.report.ModuleReport;
import io.github.rnachoc.migra.rewrite.report.Risk;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.junit.jupiter.api.Test;

/**
 * Checks which steps applications of different ages need.
 *
 * @author Ignacio Rodriguez Caro
 */
class PlanBuilderTest {

    /** Returns the inventory of an application with one module. */
    private static Inventory inventory(int java, Map<String, String> plugins, List<PackageUse> packages,
                                       Library... libraries) {
        ModuleReport module = new ModuleReport(".", "g:a", "war", java, 1, 1, new TreeMap<>(plugins),
                new Risk(Risk.Level.LOW, Map.of()));
        return new Inventory(1, java, List.of(module), packages, List.of(), List.of(), List.of(libraries),
                new Advisories("", Map.of(), List.of()), List.of());
    }

    /** Returns a library that the only module declares. */
    private static Library library(String group, String artifact, String version) {
        return new Library(new Coordinates(group, artifact, version, "jar", ""), "compile", List.of("."), List.of("."),
                List.of(), List.of(), List.of());
    }

    /** Returns the ids of the steps of a plan. */
    private static List<Step> steps(Inventory inventory) {
        return new PlanBuilder().build(inventory).steps().stream().map(Plan.PlannedStep::id).toList();
    }

    /** An application that is at the target needs nothing. */
    @Test
    void aMigratedApplicationNeedsNothing() {
        Plan plan = new PlanBuilder().build(inventory(25, Map.of(), List.of(),
                library("org.springframework.boot", "spring-boot", "4.2.1"),
                library("org.springframework", "spring-core", "7.1.0")));

        assertEquals(List.of(), plan.steps());
        assertEquals(Step.values().length, plan.notNeeded().size());
    }

    /** An application half way only gets the rest of the steps. */
    @Test
    void anApplicationHalfWayGetsTheRest() {
        assertEquals(List.of(Step.BOOT_3_5, Step.BOOT_4_0, Step.JAVA_25, Step.BOOT_4_2),
                steps(inventory(17, Map.of(), List.of(), library("org.springframework.boot", "spring-boot", "2.7.18"),
                        library("org.springframework", "spring-core", "5.3.31"))));
    }

    /** A plugin with a known limit asks for a step, and the reason names it. */
    @Test
    void anOldPluginNeedsAStep() {
        Plan plan = new PlanBuilder().build(inventory(25, Map.of(
                "org.apache.maven.plugins:maven-war-plugin", "2.2", "org.jacoco:jacoco-maven-plugin", "0.8.14",
                "org.example:other-plugin", "0.1"), List.of(),
                library("org.springframework.boot", "spring-boot", "4.2.1")));

        assertEquals("maven-war-plugin 2.2 is older than 3.3.0", plan.steps().getFirst().reason());
        assertEquals(1, plan.steps().size());
    }

    /** Code that uses an old library needs its step even when another library brings it. */
    @Test
    void aUseWithoutADeclarationCounts() {
        PackageUse use = new PackageUse("org.joda.time", FindingKind.MOVED_PACKAGE, Step.JAVA_TIME, ".", false,
                List.of("A.java", "B.java"));
        Plan plan = new PlanBuilder().build(inventory(25, Map.of(), List.of(use),
                library("org.springframework.boot", "spring-boot", "4.2.1")));

        assertEquals(List.of(Step.JAVA_TIME), plan.steps().stream().map(Plan.PlannedStep::id).toList());
        assertEquals(Map.of(SeenBy.COMPILER, 2L, SeenBy.TESTS, 0L), plan.steps().getFirst().findings());
        assertEquals(List.of("."), plan.steps().getFirst().modules());
    }
}
