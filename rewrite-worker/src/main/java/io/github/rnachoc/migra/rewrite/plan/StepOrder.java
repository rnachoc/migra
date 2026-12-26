package io.github.rnachoc.migra.rewrite.plan;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Deque;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Which step has to come before which, and why. The edges are fixed. An application only decides which steps it needs.
 *
 * @author Ignacio Rodriguez Caro
 */
public final class StepOrder {

    /**
     * One reason for an order.
     *
     * @param source where the reason was read
     */
    public record Edge(Step before, Step after, String reason, String source) {
    }

    private static final String SPRING_VERSIONS =
            "https://github.com/spring-projects/spring-framework/wiki/Spring-Framework-Versions";
    private static final String BOOT_3_GUIDE =
            "https://github.com/spring-projects/spring-boot/wiki/Spring-Boot-3.0-Migration-Guide";
    private static final String BOOT_4_GUIDE =
            "https://github.com/spring-projects/spring-boot/wiki/Spring-Boot-4.0-Migration-Guide";
    private static final String HIBERNATE_SERIES =
            "https://github.com/hibernate/hibernate.org/tree/production/_data/projects/orm/releases";

    /** Every edge of the full graph. */
    public static final List<Edge> EDGES = List.of(
            new Edge(Step.BUILD_PLUGINS, Step.JUNIT_5, "Surefire runs JUnit 5 tests from version 2.22.0",
                    "https://junit.org/junit5/docs/5.8.2/user-guide/"),
            new Edge(Step.SPRING_5_3, Step.JUNIT_5, "SpringExtension, for tests with a Spring context, exists from Spring 5.0",
                    "https://docs.spring.io/spring-framework/docs/5.0.x/javadoc-api/org/springframework/test/context/junit/jupiter/SpringExtension.html"),
            new Edge(Step.LOG4J_2, Step.BOOT_2_7, "Spring Boot has no support for log4j 1 from version 1.4",
                    "https://github.com/spring-projects/spring-boot/wiki/Spring-Boot-1.4-Release-Notes"),
            new Edge(Step.SPRING_5_3, Step.BOOT_2_7, "Spring Boot 2.7 is built on Spring Framework 5.3",
                    "https://docs.spring.io/spring-boot/docs/2.7.18/reference/html/getting-started.html"),
            new Edge(Step.BUILD_PLUGINS, Step.JAVA_11, "the compiler plugin knows the release option from version 3.6",
                    "https://maven.apache.org/plugins/maven-compiler-plugin/compile-mojo.html"),
            new Edge(Step.SPRING_5_3, Step.JAVA_11, "Spring Framework 5.3 supports JDK 8 to 21, and 4.3 is not on the list any more",
                    SPRING_VERSIONS),
            new Edge(Step.BOOT_2_7, Step.JAVA_11, "it brings Hibernate 5.6, whose line is tested with Java 8, 11 and 17",
                    HIBERNATE_SERIES),
            new Edge(Step.JAVA_11, Step.JAVA_17, "one JDK jump at a time, so that a red gate points to one release",
                    "docs/adr/0011-analyzer-that-reads-bytecode-and-a-plan-with-fixed-edges.md"),
            new Edge(Step.BOOT_2_7, Step.BOOT_3_5, "the guide of Spring Boot 3.0 starts from the latest 2.7", BOOT_3_GUIDE),
            new Edge(Step.JAVA_17, Step.BOOT_3_5, "Spring Boot 3 requires Java 17", BOOT_3_GUIDE),
            new Edge(Step.BOOT_3_5, Step.BOOT_4_0, "the guide of Spring Boot 4.0 starts from the latest 3.5", BOOT_4_GUIDE),
            new Edge(Step.JUNIT_5, Step.BOOT_4_0, "Spring Framework 7 deprecates its support for JUnit 4",
                    "https://github.com/spring-projects/spring-framework/wiki/Spring-Framework-7.0-Release-Notes"),
            new Edge(Step.JAVA_17, Step.JAVA_25, "one JDK jump at a time, so that a red gate points to one release",
                    "docs/adr/0011-analyzer-that-reads-bytecode-and-a-plan-with-fixed-edges.md"),
            new Edge(Step.BOOT_4_0, Step.JAVA_25, "it brings Hibernate 7.1, the first line here that is tested with Java 25",
                    HIBERNATE_SERIES),
            new Edge(Step.BOOT_4_0, Step.BOOT_4_2, "the open source recipes end at Spring Boot 4.0 (ADR 0001)",
                    "docs/adr/0001-verified-facts-and-pinned-versions.md"));

    /** Not meant to be created. */
    private StepOrder() {
    }

    /**
     * Returns the direct dependencies of each step inside a set of steps. When a step between two others is not in the
     * set, the order through it is kept with a reason that says so, unless the other dependencies imply it already.
     */
    public static Map<Step, Map<Step, String>> dependencies(Set<Step> steps) {
        Map<Step, Map<Step, String>> result = new EnumMap<>(Step.class);
        for (Step step : steps) {
            Map<Step, String> direct = new EnumMap<>(Step.class);
            for (Edge edge : EDGES) {
                if (edge.after() == step && steps.contains(edge.before())) {
                    direct.put(edge.before(), edge.reason());
                }
            }
            result.put(step, direct);
        }
        for (Step step : steps) {
            for (Map.Entry<Step, Step> carried : throughMissing(step, steps).entrySet()) {
                if (!reaches(step, carried.getKey(), result)) {
                    result.get(step).put(carried.getKey(),
                            "it comes before " + carried.getValue().id() + ", which this application does not need");
                }
            }
        }
        return result;
    }

    /** Returns the steps before a step that are only connected through missing ones, each with that missing one. */
    private static Map<Step, Step> throughMissing(Step step, Set<Step> steps) {
        Map<Step, Step> found = new EnumMap<>(Step.class);
        Deque<Step> missing = new ArrayDeque<>();
        Set<Step> seen = EnumSet.noneOf(Step.class);
        missing.add(step);
        while (!missing.isEmpty()) {
            Step current = missing.remove();
            for (Edge edge : EDGES) {
                if (edge.after() != current) {
                    continue;
                }
                if (steps.contains(edge.before())) {
                    if (current != step) {
                        found.putIfAbsent(edge.before(), current);
                    }
                } else if (seen.add(edge.before())) {
                    missing.add(edge.before());
                }
            }
        }
        return found;
    }

    /** Says whether a step depends on another one, directly or not. */
    private static boolean reaches(Step from, Step target, Map<Step, Map<Step, String>> dependencies) {
        for (Step before : dependencies.get(from).keySet()) {
            if (before == target || reaches(before, target, dependencies)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Orders steps so that each one comes after its dependencies. Of the steps that are ready, the first one of
     * {@link Step} goes first, so there is only one result.
     *
     * @throws IllegalStateException if the dependencies have a cycle
     */
    public static List<Step> sort(Map<Step, ? extends Collection<Step>> dependencies) {
        List<Step> sorted = new ArrayList<>();
        Set<Step> waiting = EnumSet.noneOf(Step.class);
        waiting.addAll(dependencies.keySet());
        while (!waiting.isEmpty()) {
            Step next = waiting.stream().filter(step -> sorted.containsAll(dependencies.get(step))).findFirst()
                    .orElseThrow(() -> new IllegalStateException("the steps have a cycle: " + waiting));
            sorted.add(next);
            waiting.remove(next);
        }
        return sorted;
    }
}
