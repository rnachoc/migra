package io.github.rnachoc.migra.rewrite.report;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.github.rnachoc.migra.rewrite.plan.Step;
import java.util.List;
import java.util.TreeSet;
import java.util.stream.Stream;

/**
 * What the agent is told about a step: its name and what the application still has that the step must remove. The agent
 * reads it in {@code agent/src/migra_agent/task.py}.
 *
 * @author Ignacio Rodriguez Caro
 */
public record StepTask(int schema, String step, String title, @JsonProperty("java_after") int javaAfter,
        List<Remaining> findings) {

    private static final int SCHEMA = 1;
    private static final int MOST = 200;

    /** A name that has to go and where it is. The file is a class or a module when the evidence is bytecode. */
    public record Remaining(String file, String subject) implements Comparable<Remaining> {

        /** Orders by file and then by name. */
        @Override
        public int compareTo(Remaining other) {
            int byFile = file.compareTo(other.file);
            return byFile != 0 ? byFile : subject.compareTo(other.subject);
        }
    }

    /** Describes a step of an application that does not build, so nobody could analyze it. */
    public static StepTask of(Step step, int java) {
        return new StepTask(SCHEMA, step.id(), step.title(), java, List.of());
    }

    /** Describes a step with what the analyzer found for it, without repeats. */
    public static StepTask of(Step step, int java, Inventory inventory) {
        Stream<Remaining> inFiles = inventory.findings().stream().filter(finding -> finding.step() == step)
                .map(finding -> new Remaining(finding.file(), finding.subject()));
        Stream<Remaining> inCode = inventory.packages().stream().filter(use -> use.step() == step)
                .map(use -> new Remaining(use.module(), use.packageName()));
        TreeSet<Remaining> found = new TreeSet<>(Stream.concat(inFiles, inCode).toList());
        return new StepTask(SCHEMA, step.id(), step.title(), java, found.stream().limit(MOST).toList());
    }
}
