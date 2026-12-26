package io.github.rnachoc.migra.rewrite;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Runs the commands as the scripts do.
 *
 * @author Ignacio Rodriguez Caro
 */
class RecipeCommandsTest {

    @TempDir
    private Path directory;

    /** Runs one command and returns what it printed. */
    private static String run(String... arguments) {
        ByteArrayOutputStream printed = new ByteArrayOutputStream();
        assertTrue(new RecipeCommands("/workspace", new PrintStream(printed, true, StandardCharsets.UTF_8))
                .run(List.of(arguments)));
        return printed.toString(StandardCharsets.UTF_8).strip();
    }

    /** The recipes of a step come in the form that the plugin takes. A step without recipes gives an empty line. */
    @Test
    void printsRecipes() {
        assertEquals("org.openrewrite.java.migrate.jakarta.JakartaEE10,"
                + "org.openrewrite.java.spring.boot3.UpgradeSpringBoot_3_5", run("recipes", "boot-3.5"));
        assertEquals("", run("recipes", "boot-4.2"));
        assertEquals("no step is called boot-9",
                assertThrows(AnalysisException.class, () -> run("recipes", "boot-9")).getMessage());
    }

    /** A plan becomes one line per step. No JDK older than 8 builds one. */
    @Test
    void printsSteps() throws IOException {
        Path plan = Sources.write(directory, "plan.json", """
                {"steps":[{"id":"log4j-2","java_before":6,"java_after":7,"depends_on":[]},
                {"id":"java-11","java_before":8,"java_after":11,"depends_on":[{"step":"spring-5.3"},{"step":"boot-2.7"}]}]}
                """);

        assertEquals(List.of("log4j-2 8 8 -", "java-11 8 11 spring-5.3,boot-2.7"),
                run("steps", plan.toString()).lines().toList());
    }

    /** A plan is a file that others can write, and its names go to a shell. */
    @Test
    void refusesAPlanWithAnUnknownStep() throws IOException {
        Path plan = Sources.write(directory, "plan.json", "{\"steps\":[{\"id\":\"; ls\"}]}");

        assertThrows(AnalysisException.class, () -> run("steps", plan.toString()));
    }

    /** The changes land in the workspace, and the report says who made them. */
    @Test
    void takesChanges() throws IOException {
        Sources.write(directory, "workspace/A.java", "before");
        Sources.write(directory, "copy/A.java", "after");
        Sources.write(directory, "copy/B.java", "written by the build");
        Sources.write(directory, "copy/pom.xml", "<project/>");
        Sources.write(directory, "workspace/pom.xml", "<project/>");
        Sources.write(directory, "copy/target/org.openrewrite.table.SourcesFileResults.csv",
                "sourcePath,afterSourcePath,recipe\nA.java,A.java,a.Rename\n");
        Path log = Sources.write(directory, "log", "[WARNING] Failed to download g:a:1 from g:b:1. Attempted URIs:");
        Path report = directory.resolve("report.json");

        assertEquals("2 files changed, 1 artifacts not found", run("take-changes", "java-time", "8",
                directory.resolve("workspace").toString(), directory.resolve("copy").toString(), log.toString(),
                report.toString()));

        assertEquals("after", Files.readString(directory.resolve("workspace/A.java")));
        JsonNode json = JsonMapper.builder().build().readTree(Files.readAllBytes(report));
        assertEquals("java-time", json.path("step").asString());
        assertEquals("[\"org.openrewrite.java.joda.time.NoJodaTime\"]", json.path("recipes").toString());
        assertEquals("{\"path\":\"A.java\",\"change\":\"CHANGED\",\"recipes\":[\"a.Rename\"]}",
                json.path("files").path(0).toString());
        assertEquals("{\"path\":\"B.java\",\"change\":\"ADDED\",\"recipes\":[]}", json.path("files").path(1).toString());
        assertEquals("[\"g:a:1\"]", json.path("unresolved").toString());
    }

    /** The task of a step has what the analyzer still finds for it, and nothing of the other steps. */
    @Test
    void describesAStepOfABuiltApplication() throws IOException {
        LegacyApp app = new LegacyApp(directory);
        Path file = directory.resolve("task.json");

        assertEquals("needed", run("task", "log4j-2", "8", file.toString(), app.directory().toString(),
                app.repository().toString()));
        JsonNode task = JsonMapper.builder().build().readTree(Files.readAllBytes(file));
        assertEquals("log4j 1 to log4j 2", task.path("title").asString());
        assertEquals(8, task.path("java_after").asInt());
        assertTrue(task.path("findings").size() > 0);
        task.path("findings").forEach(finding ->
                assertTrue(finding.path("subject").asString().startsWith("org.apache.log4j"), finding.toString()));

        assertEquals("done", run("task", "commons-lang-3", "8", file.toString(), app.directory().toString(),
                app.repository().toString()));
        assertEquals(0, JsonMapper.builder().build().readTree(Files.readAllBytes(file)).path("findings").size());
    }

    /** Without a build there is only the name of the step. */
    @Test
    void describesAStepWithoutABuild() throws IOException {
        Path file = directory.resolve("task.json");

        assertEquals("unknown", run("task", "java-25", "25", file.toString()));
        assertEquals("{\"schema\":1,\"step\":\"java-25\",\"title\":\"Java 17 to 25\",\"java_after\":25,\"findings\":[]}",
                JsonMapper.builder().build().readTree(Files.readAllBytes(file)).toString());
    }

    /** Another command, or one with a wrong number of arguments, is not one of these. */
    @Test
    void leavesOtherCommands() {
        RecipeCommands commands = new RecipeCommands("/workspace", System.out);

        assertFalse(commands.run(List.of()));
        assertFalse(commands.run(List.of("report")));
        assertFalse(commands.run(List.of("steps")));
        assertFalse(commands.run(List.of("task", "java-11")));
    }
}
