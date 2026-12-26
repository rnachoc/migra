package io.github.rnachoc.migra.rewrite.recipe;

import io.github.rnachoc.migra.rewrite.plan.Step;
import java.util.List;
import java.util.SortedMap;
import java.util.TreeSet;

/**
 * What the recipes of a step did, for the evidence of its pull request. It has names and paths, and no source code.
 *
 * @param schema     version of this format
 * @param java       release of the JDK that ran the recipes
 * @param recipes    the recipes of the plan, in order
 * @param files      every changed file
 * @param unresolved artifacts that OpenRewrite could not read. A change that needs one of them is missing.
 * @author Ignacio Rodriguez Caro
 */
public record RecipeReport(int schema, Step step, int java, List<String> recipes, List<ChangedFile> files,
                           List<String> unresolved) {

    private static final int SCHEMA = 1;

    /**
     * One changed file.
     *
     * @param recipes the single recipes that say they changed it. Empty if none does.
     */
    public record ChangedFile(String path, SourceTree.Change change, List<String> recipes) {
    }

    /** Joins the changes that were found with what OpenRewrite says about them. */
    public static RecipeReport of(Step step, int java, SortedMap<String, SourceTree.Change> changes,
                                  RecipeResults results) {
        List<ChangedFile> files = changes.entrySet().stream().map(change -> new ChangedFile(change.getKey(),
                change.getValue(), List.copyOf(results.recipesByFile().getOrDefault(change.getKey(), new TreeSet<>()))))
                .toList();
        return new RecipeReport(SCHEMA, step, java, step.recipes(), files, List.copyOf(results.unresolved()));
    }
}
