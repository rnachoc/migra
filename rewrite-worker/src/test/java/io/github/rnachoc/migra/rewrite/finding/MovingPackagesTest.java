package io.github.rnachoc.migra.rewrite.finding;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.rnachoc.migra.rewrite.plan.Step;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Checks which packages belong to a step.
 *
 * @author Ignacio Rodriguez Caro
 */
class MovingPackagesTest {

    /** Names of classes, of packages and of subpackages lead to the step that moves them. */
    @ParameterizedTest
    @CsvSource({
        "javax.persistence.Entity, BOOT_3_5",
        "javax.persistence, BOOT_3_5",
        "javax.servlet.http.HttpServlet, BOOT_3_5",
        "org.apache.log4j.Logger, LOG4J_2",
        "org.apache.commons.lang.StringUtils, COMMONS_LANG_3",
        "org.joda.time.DateTime, JAVA_TIME",
        "org.junit.Test, JUNIT_5",
        "junit.framework.TestCase, JUNIT_5",
        "com.fasterxml.jackson.databind.ObjectMapper, BOOT_4_0",
    })
    void findsTheStepThatMovesAName(String name, Step step) {
        assertEquals(Optional.of(step), MovingPackages.stepThatMoves(name));
    }

    /** What stays in the JDK, what is already new and what only looks alike does not move. */
    @ParameterizedTest
    @ValueSource(strings = {"javax.sql.DataSource", "javax.crypto.Cipher", "javax.transaction.xa.XAResource",
        "javax.annotation.processing.Processor", "javax.persistencex.Entity", "javax", "org.apache.commons.lang3.StringUtils",
        "org.apache.logging.log4j.Logger", "org.junit.jupiter.api.Test", "com.fasterxml.jackson.annotation.JsonValue",
        "org.springframework.web.bind.annotation.RestController"})
    void otherNamesDoNotMove(String name) {
        assertEquals(Optional.empty(), MovingPackages.stepThatMoves(name));
    }

    /** A library that keeps its packages and changes its behavior is a different kind, which only tests notice. */
    @Test
    void tellsAMajorUpgradeFromAMove() {
        MovingPackages.Rule rule = MovingPackages.ruleFor("org.hibernate.Session").orElseThrow();

        assertEquals(FindingKind.MAJOR_UPGRADE, rule.kind());
        assertEquals(SeenBy.TESTS, rule.kind().seenBy());
        assertEquals(Step.BOOT_3_5, rule.step());
    }

    /** The annotations of the jar {@code jsr305} share a package with the ones of Java EE, and only the second move. */
    @Test
    void tellsApartTheOwnersOfTheAnnotations() {
        assertEquals(Optional.of(Step.BOOT_3_5), MovingPackages.stepThatMoves("javax.annotation.PostConstruct"));
        assertEquals(Optional.of(Step.BOOT_3_5), MovingPackages.stepThatMoves("javax.annotation.security.RolesAllowed"));
        assertTrue(MovingPackages.ruleFor("javax.annotation.Nonnull").isEmpty());
        assertTrue(MovingPackages.ruleFor("javax.annotation.concurrent.GuardedBy").isEmpty());
        assertTrue(MovingPackages.ruleFor("javax.annotation.processing.Processor").isEmpty());
    }

    /** Only packages of Java EE count for the libraries of the application. */
    @Test
    void knowsThePackagesOfJavaEe() {
        assertEquals(Optional.of("javax.servlet"), MovingPackages.javaEePackageOf("javax.servlet.http.HttpServlet"));
        assertTrue(MovingPackages.javaEePackageOf("org.apache.log4j.Logger").isEmpty());
        assertTrue(MovingPackages.javaEePackageOf("javax.sql.DataSource").isEmpty());
    }
}
