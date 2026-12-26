package io.github.rnachoc.migra.rewrite.plan;

import com.fasterxml.jackson.annotation.JsonValue;
import java.util.List;

/**
 * Every step a migration can have, in the order they run when nothing else decides. The recipes are the ones of ADR
 * 0001, which says how their names were checked.
 *
 * @author Ignacio Rodriguez Caro
 */
public enum Step {
    BUILD_PLUGINS("build-plugins", "Build plugins that work up to Java 25", 0, List.of()),
    LOG4J_2("log4j-2", "log4j 1 to log4j 2", 0, List.of("org.openrewrite.java.logging.log4j.Log4j1ToLog4j2")),
    COMMONS_LANG_3("commons-lang-3", "commons-lang 2 to 3", 0,
            List.of("org.openrewrite.apache.commons.lang.UpgradeApacheCommonsLang_2_3")),
    JAVA_TIME("java-time", "Joda-Time to java.time", 0, List.of("org.openrewrite.java.joda.time.NoJodaTime")),
    SPRING_5_3("spring-5.3", "Spring Framework 5.3 and the Spring Security that goes with it", 0,
            List.of("org.openrewrite.java.spring.framework.UpgradeSpringFramework_5_3")),
    JUNIT_5("junit-5", "JUnit 4 to JUnit 5", 0,
            List.of("org.openrewrite.java.testing.junit5.JUnit5BestPractices")),
    BOOT_2_7("boot-2.7", "Spring Boot 2.7 as a bridge, with Hibernate 5.6", 0,
            List.of("org.openrewrite.java.spring.boot2.UpgradeSpringBoot_2_7")),
    JAVA_11("java-11", "Java 8 to 11, with JAXB and JAX-WS as libraries", 11,
            List.of("org.openrewrite.java.migrate.Java8toJava11")),
    JAVA_17("java-17", "Java 11 to 17", 17, List.of("org.openrewrite.java.migrate.UpgradeToJava17")),
    BOOT_3_5("boot-3.5", "javax to jakarta, with Spring Boot 3.5, Spring Framework 6.2 and Hibernate 6.6", 0,
            List.of("org.openrewrite.java.migrate.jakarta.JakartaEE10",
                    "org.openrewrite.java.spring.boot3.UpgradeSpringBoot_3_5")),
    BOOT_4_0("boot-4.0", "Spring Boot 4.0, with Spring Framework 7.0 and Hibernate 7.1", 0,
            List.of("org.openrewrite.java.spring.boot4.UpgradeSpringBoot_4_0",
                    "org.openrewrite.hibernate.MigrateToHibernate71")),
    JAVA_25("java-25", "Java 17 to 25", 25, List.of("org.openrewrite.java.migrate.UpgradeToJava25")),
    /** No open source recipe covers this one, so only the agent works on it (ADR 0001). */
    BOOT_4_2("boot-4.2", "Spring Boot 4.2, with Spring Framework 7.1 and Hibernate 7.4", 0, List.of());

    private final String id;
    private final String title;
    private final int java;
    private final List<String> recipes;

    /** Describes a step. Java is the release it moves to, or 0 when it does not change it. */
    Step(String id, String title, int java, List<String> recipes) {
        this.id = id;
        this.title = title;
        this.java = java;
        this.recipes = recipes;
    }

    /** Returns the name in the reports, in branches and in the audit log. */
    @JsonValue
    public String id() {
        return id;
    }

    /** Returns what a person reads. */
    public String title() {
        return title;
    }

    /** Returns the Java release that the step moves to, or 0. */
    public int java() {
        return java;
    }

    /** Returns the recipes that run before the agent, in order. */
    public List<String> recipes() {
        return recipes;
    }

    /** Returns the step with a name. */
    public static Step named(String id) {
        for (Step step : values()) {
            if (step.id.equals(id)) {
                return step;
            }
        }
        throw new IllegalArgumentException("no step is called " + id);
    }

    /** Returns the step that moves to a Java release. */
    public static Step forJava(int release) {
        for (Step step : values()) {
            if (step.java == release) {
                return step;
            }
        }
        throw new IllegalArgumentException("no step for Java " + release);
    }
}
