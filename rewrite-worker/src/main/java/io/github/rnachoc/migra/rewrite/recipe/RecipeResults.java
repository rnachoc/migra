package io.github.rnachoc.migra.rewrite.recipe;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.SortedSet;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * What OpenRewrite says about one run: which recipe changed which file, and which artifacts it could not read. It comes
 * from a sandbox where the build of the application also runs, so it explains the changes and does not prove them.
 *
 * @param recipesByFile the recipes that changed each file, by its path after the run
 * @param unresolved    artifacts that no repository gave. A recipe then leaves out a change without an error.
 * @author Ignacio Rodriguez Caro
 */
public record RecipeResults(Map<String, SortedSet<String>> recipesByFile, SortedSet<String> unresolved) {

    private static final String RESULTS = "org.openrewrite.table.SourcesFileResults.csv";
    private static final String AFTER = "afterSourcePath";
    private static final String BEFORE = "sourcePath";
    private static final String RECIPE = "recipe";
    private static final Pattern UNRESOLVED =
            Pattern.compile("\\[WARNING] +Failed to download ([\\w.-]+:[\\w.-]+(?::[\\w.+-]+)?)(?= from |\\. )");
    private static final Pattern FIELD = Pattern.compile("(?:\"((?:[^\"]|\"\")*)\"|([^,]*))(,|$)");

    /** Reads the tables that the plugin left in the build directories of an application, and the output of the run. */
    public static RecipeResults read(Path app, Path log) {
        Map<String, SortedSet<String>> recipes = new TreeMap<>();
        try (Stream<Path> files = Files.walk(app)) {
            for (Path table : files.filter(file -> file.endsWith(RESULTS) && Files.isRegularFile(file)).sorted().toList()) {
                addResults(Files.readAllLines(table, StandardCharsets.UTF_8), recipes);
            }
            SortedSet<String> unresolved = new TreeSet<>();
            Matcher matcher = UNRESOLVED.matcher(Files.readString(log, StandardCharsets.ISO_8859_1));
            while (matcher.find()) {
                unresolved.add(matcher.group(1));
            }
            return new RecipeResults(recipes, unresolved);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** Adds the lines of one table. The lines before the header start with a number sign. */
    private static void addResults(List<String> lines, Map<String, SortedSet<String>> recipes) {
        List<String> header = List.of();
        for (String line : lines) {
            if (line.startsWith("#") || line.isBlank()) {
                continue;
            }
            List<String> fields = fields(line);
            if (header.isEmpty()) {
                header = fields;
                if (!header.containsAll(List.of(AFTER, BEFORE, RECIPE))) {
                    return;
                }
            } else if (fields.size() == header.size()) {
                String after = fields.get(header.indexOf(AFTER));
                String file = after.isEmpty() ? fields.get(header.indexOf(BEFORE)) : after;
                recipes.computeIfAbsent(file, name -> new TreeSet<>()).add(fields.get(header.indexOf(RECIPE)));
            }
        }
    }

    /** Splits a line at its commas, except those between quotes. */
    static List<String> fields(String line) {
        List<String> fields = new ArrayList<>();
        Matcher matcher = FIELD.matcher(line);
        while (matcher.lookingAt()) {
            fields.add(matcher.group(1) == null ? matcher.group(2) : matcher.group(1).replace("\"\"", "\""));
            if (matcher.group(3).isEmpty()) {
                break;
            }
            matcher.region(matcher.end(), line.length());
        }
        return fields;
    }
}
