package io.github.rnachoc.migra.rewrite.finding;

import io.github.rnachoc.migra.rewrite.plan.Step;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * The packages that a step of the migration renames, replaces or upgrades to another major version.
 *
 * <p>Only part of {@code javax} moves to {@code jakarta}: what belongs to Java EE. {@code javax.sql} or
 * {@code javax.crypto} are part of the JDK and stay. The list is the one of the Jakarta EE 9 platform specification,
 * https://jakarta.ee/specifications/platform/9/jakarta-platform-spec-9.html, plus the APIs that left the JDK with JEP
 * 320.
 *
 * <p>{@code javax.annotation} has two owners. {@code javax.annotation.PostConstruct} and the rest of Jakarta Annotations
 * move. {@code javax.annotation.Nonnull} and the rest of the jar {@code jsr305} belong to no platform and stay.
 *
 * <p>The libraries that count as a major upgrade are those whose migration guides list changes that still compile:
 * Hibernate 6 (https://github.com/hibernate/hibernate-orm/blob/6.0/migration-guide.adoc), Spring MVC 6 with its path
 * matching (https://github.com/spring-projects/spring-framework/wiki/Spring-Framework-6.0-Release-Notes) and Spring
 * Security 6 (https://docs.spring.io/spring-security/reference/6.5/migration/index.html).
 *
 * @author Ignacio Rodriguez Caro
 */
public final class MovingPackages {

    /**
     * What happens to a package and everything below it.
     *
     * @param except subpackages and classes that the rule does not cover
     * @author Ignacio Rodriguez Caro
     */
    public record Rule(String name, FindingKind kind, Step step, List<String> except) {

        /** Creates a rule for a package that a step renames or replaces, except some of what is in it. */
        private static Rule moves(String name, Step step, String... except) {
            return new Rule(name, FindingKind.MOVED_PACKAGE, step, List.of(except));
        }

        /** Creates a rule for a library that keeps its packages and changes its behavior. */
        private static Rule changes(String name, Step step) {
            return new Rule(name, FindingKind.MAJOR_UPGRADE, step, List.of());
        }

        /** Says whether a class or a subpackage lies in this package. */
        private boolean covers(String qualifiedName) {
            return isIn(qualifiedName, name) && except.stream().noneMatch(kept -> isIn(qualifiedName, kept));
        }

        /** Says whether a name is a package or something in it. */
        private static boolean isIn(String qualifiedName, String packageName) {
            return qualifiedName.equals(packageName) || qualifiedName.startsWith(packageName + ".");
        }
    }

    /** Read from {@code com.google.code.findbugs:jsr305:3.0.2}. {@code processing} is part of the JDK. */
    private static final String[] NOT_JAKARTA_ANNOTATIONS = Stream.of("processing", "concurrent", "meta",
            "CheckForNull", "CheckForSigned", "CheckReturnValue", "Detainted", "MatchesPattern", "Nonnegative", "Nonnull",
            "Nullable", "OverridingMethodsMustInvokeSuper", "ParametersAreNonnullByDefault",
            "ParametersAreNullableByDefault", "PropertyKey", "RegEx", "Signed", "Syntax", "Tainted", "Untainted",
            "WillClose", "WillCloseWhenClosed", "WillNotClose")
            .map(name -> "javax.annotation." + name).toArray(String[]::new);

    private static final List<Rule> RULES = List.of(
            Rule.moves("javax.activation", Step.BOOT_3_5),
            Rule.moves("javax.annotation", Step.BOOT_3_5, NOT_JAKARTA_ANNOTATIONS),
            Rule.moves("javax.batch", Step.BOOT_3_5),
            Rule.moves("javax.decorator", Step.BOOT_3_5),
            Rule.moves("javax.ejb", Step.BOOT_3_5),
            Rule.moves("javax.el", Step.BOOT_3_5),
            Rule.moves("javax.enterprise", Step.BOOT_3_5),
            Rule.moves("javax.faces", Step.BOOT_3_5),
            Rule.moves("javax.inject", Step.BOOT_3_5),
            Rule.moves("javax.interceptor", Step.BOOT_3_5),
            Rule.moves("javax.jms", Step.BOOT_3_5),
            Rule.moves("javax.json", Step.BOOT_3_5),
            Rule.moves("javax.jws", Step.BOOT_3_5),
            Rule.moves("javax.mail", Step.BOOT_3_5),
            Rule.moves("javax.persistence", Step.BOOT_3_5),
            Rule.moves("javax.resource", Step.BOOT_3_5),
            Rule.moves("javax.security.auth.message", Step.BOOT_3_5),
            Rule.moves("javax.security.enterprise", Step.BOOT_3_5),
            Rule.moves("javax.security.jacc", Step.BOOT_3_5),
            Rule.moves("javax.servlet", Step.BOOT_3_5),
            Rule.moves("javax.transaction", Step.BOOT_3_5, "javax.transaction.xa"),
            Rule.moves("javax.validation", Step.BOOT_3_5),
            Rule.moves("javax.websocket", Step.BOOT_3_5),
            Rule.moves("javax.ws.rs", Step.BOOT_3_5),
            Rule.moves("javax.xml.bind", Step.BOOT_3_5),
            Rule.moves("javax.xml.soap", Step.BOOT_3_5),
            Rule.moves("javax.xml.ws", Step.BOOT_3_5),
            Rule.moves("org.apache.log4j", Step.LOG4J_2),
            Rule.moves("org.apache.commons.lang", Step.COMMONS_LANG_3),
            Rule.moves("org.joda.time", Step.JAVA_TIME),
            Rule.moves("junit.framework", Step.JUNIT_5),
            Rule.moves("org.junit", Step.JUNIT_5, "org.junit.jupiter", "org.junit.platform", "org.junit.vintage"),
            Rule.moves("com.fasterxml.jackson", Step.BOOT_4_0, "com.fasterxml.jackson.annotation"),
            Rule.changes("org.hibernate", Step.BOOT_3_5),
            Rule.changes("org.springframework.security", Step.BOOT_3_5),
            Rule.changes("org.springframework.web", Step.BOOT_3_5));

    /** Not meant to be created. */
    private MovingPackages() {
    }

    /** Returns the rule that covers a class or a package, if there is one. */
    public static Optional<Rule> ruleFor(String qualifiedName) {
        return RULES.stream().filter(rule -> rule.covers(qualifiedName)).findFirst();
    }

    /** Returns the step that moves a class or a package, if there is one. */
    public static Optional<Step> stepThatMoves(String qualifiedName) {
        return ruleFor(qualifiedName).filter(rule -> rule.kind() == FindingKind.MOVED_PACKAGE).map(Rule::step);
    }

    /** Returns the package if it is one that moves from {@code javax} to {@code jakarta}. */
    public static Optional<String> javaEePackageOf(String qualifiedName) {
        return qualifiedName.startsWith("javax.") ? ruleFor(qualifiedName).map(Rule::name) : Optional.empty();
    }
}
