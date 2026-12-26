package io.github.rnachoc.migra.rewrite;

import io.github.rnachoc.migra.rewrite.cve.Advisories;
import io.github.rnachoc.migra.rewrite.inspect.Analyzer;
import io.github.rnachoc.migra.rewrite.plan.PlanBuilder;
import io.github.rnachoc.migra.rewrite.plan.Step;
import io.github.rnachoc.migra.rewrite.project.ProjectReader;
import io.github.rnachoc.migra.rewrite.recipe.RecipeReport;
import io.github.rnachoc.migra.rewrite.recipe.RecipeResults;
import io.github.rnachoc.migra.rewrite.recipe.SourceTree;
import io.github.rnachoc.migra.rewrite.report.Inventory;
import io.github.rnachoc.migra.rewrite.report.JsonFiles;
import io.github.rnachoc.migra.rewrite.report.StepTask;
import java.io.IOException;
import java.io.PrintStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The commands that {@code rewrite-worker/recipes.sh} and the measurement of the recipes need. They print one line per
 * answer, so that a shell script can read them.
 *
 * @author Ignacio Rodriguez Caro
 */
final class RecipeCommands {

    static final String USAGE = """
            recipes <step>
                   steps <plan-file>
                   take-changes <step> <java> <workspace> <changed-copy> <output-of-the-run> <report-file>
                   task <step> <java> <task-file> [<app-dir> <maven-repository>]""";
    private static final String NONE = "-";

    /** The sandbox has no older JDK. */
    private static final int OLDEST_JDK = 8;
    private static final Advisories NO_ADVISORIES = new Advisories("", Map.of(), List.of());

    private final String buildRoot;
    private final PrintStream out;

    /** Creates them for builds that saw the application in one directory. The answers go to a stream. */
    RecipeCommands(String buildRoot, PrintStream out) {
        this.buildRoot = buildRoot;
        this.out = out;
    }

    /** Runs a command. Returns false if it is not one of these. */
    boolean run(List<String> arguments) {
        String command = arguments.isEmpty() ? "" : arguments.getFirst();
        if ("recipes".equals(command) && arguments.size() == 2) {
            out.println(String.join(",", step(arguments.get(1)).recipes()));
        } else if ("steps".equals(command) && arguments.size() == 2) {
            steps(Path.of(arguments.get(1)));
        } else if ("take-changes".equals(command) && arguments.size() == 7) {
            takeChanges(arguments.subList(1, 7));
        } else if ("task".equals(command) && (arguments.size() == 4 || arguments.size() == 6)) {
            task(step(arguments.get(1)), Integer.parseInt(arguments.get(2)), Path.of(arguments.get(3)),
                    arguments.subList(4, arguments.size()).stream().map(Path::of).toList());
        } else {
            return false;
        }
        return true;
    }

    /** Returns a step by its name. */
    private static Step step(String id) {
        try {
            return Step.named(id);
        } catch (IllegalArgumentException e) {
            throw new AnalysisException(e.getMessage(), e);
        }
    }

    /**
     * Prints the steps of a plan: name, Java before, Java after and the steps it depends on, or a dash. These are the JDKs
     * that build the step, so an application for Java 6 or 7 has the oldest one of the sandbox.
     */
    private void steps(Path plan) {
        JsonNode json;
        try {
            json = JsonMapper.builder().build().readTree(Files.readAllBytes(plan));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        for (JsonNode planned : json.path("steps")) {
            List<String> before = new ArrayList<>();
            planned.path("depends_on").forEach(edge -> before.add(step(edge.path("step").asString()).id()));
            out.println(step(planned.path("id").asString()).id() + " " + jdk(planned, "java_before") + " "
                    + jdk(planned, "java_after") + " " + (before.isEmpty() ? NONE : String.join(",", before)));
        }
    }

    /** Returns the JDK that builds the code of a step at one of its ends. */
    private static int jdk(JsonNode planned, String end) {
        return Math.max(OLDEST_JDK, planned.path(end).asInt());
    }

    /** Takes what the recipes changed into the workspace of a step, and writes the report about it. */
    private void takeChanges(List<String> arguments) {
        SourceTree workspace = new SourceTree(Path.of(arguments.get(2)));
        SourceTree changed = new SourceTree(Path.of(arguments.get(3)));
        var changes = workspace.changesTo(changed);
        RecipeResults results = RecipeResults.read(Path.of(arguments.get(3)), Path.of(arguments.get(4)));
        workspace.take(changed, changes);
        new JsonFiles().write(Path.of(arguments.get(5)),
                RecipeReport.of(step(arguments.get(0)), Integer.parseInt(arguments.get(1)), changes, results));
        out.println(changes.size() + " files changed, " + results.unresolved().size() + " artifacts not found");
    }

    /**
     * Writes what the agent has to know about a step. For an application that was built, it also finds what the step
     * still has to remove, and prints if the step is needed or done. Without one it prints that nobody knows.
     */
    private void task(Step step, int java, Path file, List<Path> appAndRepository) {
        if (appAndRepository.isEmpty()) {
            new JsonFiles().write(file, StepTask.of(step, java));
            out.println("unknown");
            return;
        }
        Inventory inventory = new Analyzer(appAndRepository.getLast())
                .analyze(new ProjectReader(appAndRepository.getFirst(), buildRoot).read(), NO_ADVISORIES);
        new JsonFiles().write(file, StepTask.of(step, java, inventory));
        boolean needed = new PlanBuilder().build(inventory).steps().stream().anyMatch(planned -> planned.id() == step);
        out.println(needed ? "needed" : "done");
    }
}
