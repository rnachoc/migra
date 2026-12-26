package io.github.rnachoc.migra.core.run;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Reads the plans that the analyzer wrote (ADR 0011): one directory per application, with a {@code plan.json}.
 *
 * @author Ignacio Rodriguez Caro
 */
@Component
class PlanReader {

    private static final Pattern NAME = Pattern.compile("[a-z0-9][a-z0-9.-]{0,40}");
    private static final Set<Integer> JAVA_RELEASES = Set.of(8, 11, 17, 21, 25);

    private final Path directory;
    private final JsonMapper json;

    /** Spring passes the directory. */
    PlanReader(@Value("${migra.targets-dir}") Path directory, JsonMapper json) {
        this.directory = directory;
        this.json = json;
    }

    /** Returns the steps for an application, or nothing if it has no plan. */
    Optional<List<PlannedStep>> read(String target) {
        Path file = directory.resolve(requireName(target)).resolve("plan.json");
        if (!Files.isRegularFile(file)) {
            return Optional.empty();
        }
        try {
            return Optional.of(steps(json.readTree(Files.readAllBytes(file))));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** Reads the steps. A step may only depend on steps before it. */
    private static List<PlannedStep> steps(JsonNode plan) {
        List<PlannedStep> steps = new ArrayList<>();
        Set<String> known = new HashSet<>();
        for (JsonNode node : plan.path("steps")) {
            List<String> before = new ArrayList<>();
            node.path("depends_on").forEach(edge -> before.add(edge.path("step").asString()));
            PlannedStep step = new PlannedStep(requireName(node.path("id").asString()),
                    requireJava(node.path("java_before").asInt()), requireJava(node.path("java_after").asInt()), before);
            if (!known.containsAll(before) || !known.add(step.id())) {
                throw new IllegalArgumentException("the plan has a step in the wrong order");
            }
            steps.add(step);
        }
        if (steps.isEmpty()) {
            throw new IllegalArgumentException("the plan has no steps");
        }
        return List.copyOf(steps);
    }

    /** Fails if a text is not a simple name. Names become parts of paths and of commands. */
    static String requireName(String name) {
        if (!NAME.matcher(name).matches()) {
            throw new IllegalArgumentException("a name has lowercase letters, digits, dots and dashes");
        }
        return name;
    }

    /** Fails if there is no sandbox for a release of Java. */
    private static int requireJava(int release) {
        if (!JAVA_RELEASES.contains(release)) {
            throw new IllegalArgumentException("no sandbox for Java " + release);
        }
        return release;
    }
}
