package io.github.rnachoc.migra.rewrite.recipe;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.rnachoc.migra.rewrite.Sources;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Reads tables and output in the form that the pinned plugin writes them.
 *
 * @author Ignacio Rodriguez Caro
 */
class RecipeResultsTest {

    private static final String TABLE = "target/rewrite/datatables/1/org.openrewrite.table.SourcesFileResults.csv";

    @TempDir
    private Path directory;

    /** Files have the recipes that changed them, each one once. A deleted file has its old path. */
    @Test
    void readsWhichRecipeChangedWhat() throws IOException {
        Sources.write(directory, TABLE, """
                # @name org.openrewrite.table.SourcesFileResults
                sourcePath,afterSourcePath,parentRecipe,recipe,estimatedTimeSaving,cycle
                pom.xml,pom.xml,a.Parent,a.AddDependency,300,1
                pom.xml,pom.xml,a.Parent,a.AddDependency,300,1
                pom.xml,pom.xml,,a.RemoveDependency,300,1
                "src/A,B.java",,a.Parent,a.DeleteFile,300,1
                a line that is cut
                """);
        Path log = Sources.write(directory, "log", "");

        RecipeResults results = RecipeResults.read(directory, log);

        assertEquals(Map.of("pom.xml", Set.of("a.AddDependency", "a.RemoveDependency"),
                "src/A,B.java", Set.of("a.DeleteFile")), results.recipesByFile());
        assertTrue(results.unresolved().isEmpty());
    }

    /** An artifact that could not be read is named once, with its version if there is one. */
    @Test
    void readsWhatWasNotFound() throws IOException {
        Path log = Files.writeString(directory.resolve("log"), """
                [INFO] Running recipe(s)...
                [WARNING] Failed to download jakarta.persistence:jakarta.persistence-api. Attempted URIs:
                [WARNING] Failed to download g:a:2.0.x from com.example:app:1-SNAPSHOT. Attempted URIs:
                [WARNING] Failed to download g:a:2.0.x from g:other:1. Attempted URIs:
                """);

        assertEquals(Set.of("jakarta.persistence:jakarta.persistence-api", "g:a:2.0.x"),
                RecipeResults.read(directory, log).unresolved());
    }

    /** A table with another header is of another version of the plugin, and gives nothing. */
    @Test
    void ignoresAnUnknownTable() throws IOException {
        Sources.write(directory, TABLE, "path,name\nA.java,a.Recipe\n");

        assertTrue(RecipeResults.read(directory, Sources.write(directory, "log", "")).recipesByFile().isEmpty());
    }

    /** Quotes keep commas and quotes together, and an empty field is a field. */
    @Test
    void splitsLines() {
        assertEquals(List.of("a", "", "b,c", "d\"e", ""), RecipeResults.fields("a,,\"b,c\",\"d\"\"e\","));
    }
}
