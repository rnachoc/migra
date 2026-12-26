package io.github.rnachoc.migra.toolserver.tool;

import io.github.rnachoc.migra.toolserver.Refusal;
import io.github.rnachoc.migra.toolserver.job.BuildKind;
import io.github.rnachoc.migra.toolserver.job.BuildReport;
import io.github.rnachoc.migra.toolserver.job.BuildServiceException;
import io.github.rnachoc.migra.toolserver.job.JobQueue;
import io.github.rnachoc.migra.toolserver.cheat.CheatDetector;
import io.github.rnachoc.migra.toolserver.event.EventLog;
import io.github.rnachoc.migra.toolserver.patch.DiffParser;
import io.github.rnachoc.migra.toolserver.patch.PatchService;
import io.github.rnachoc.migra.toolserver.workspace.ProtectedPaths;
import io.github.rnachoc.migra.toolserver.workspace.Text;
import io.github.rnachoc.migra.toolserver.workspace.Workspace;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * The seven tools of the agent, and the one way to call them.
 *
 * @author Ignacio Rodriguez Caro
 */
public final class Toolbox {

    private static final int MAX_FILES_LISTED = 500;
    private static final int MAX_MATCHES = 100;
    private static final int MAX_LINES = 1_000;
    private static final int DEFAULT_LINES = 400;
    private static final int MAX_RESULT_CHARACTERS = 64 * 1024;
    private static final int MAX_PATH = 400;
    private static final int MAX_LINE_NUMBER = 10_000_000;
    /** Names, `*`, `#method`, `+` and `,`. No spaces, so it cannot add another option to the Maven command. */
    private static final Pattern TEST_FILTER = Pattern.compile("[A-Za-z0-9_$*][A-Za-z0-9_.$*#+,]{0,199}");

    private final Workspace workspace;
    private final PatchService patches;
    private final JobQueue builds;
    private final MigrationNotes notes;
    private final List<Tool> tools;
    private boolean closed;

    /** Keeps the services behind the tools and defines the tools. */
    private Toolbox(Workspace workspace, PatchService patches, JobQueue builds, MigrationNotes notes) {
        this.workspace = workspace;
        this.patches = patches;
        this.builds = builds;
        this.notes = notes;
        this.tools = define();
    }

    /** @param step the directory with `workspace`, `jobs`, `runs` and `audit` (sandbox/step.sh) */
    public static Toolbox create(Path step, String stepId, Duration buildTimeout) {
        Workspace workspace = new Workspace(step.resolve("workspace"));
        EventLog events = new EventLog(step.resolve("audit/events.jsonl"), stepId, Clock.systemUTC());
        PatchService patches = new PatchService(workspace, ProtectedPaths.load(), new CheatDetector(), events);
        return new Toolbox(workspace, patches, new JobQueue(step, buildTimeout), MigrationNotes.load());
    }

    /** Returns the tools, to announce them to the agent. */
    public List<Tool> tools() {
        return tools;
    }

    /** One call at a time: a build must not see half of a patch. */
    public synchronized ToolResult call(String name, Map<String, Object> arguments) {
        if (closed) {
            return new ToolResult("the server is stopping", true);
        }
        try {
            Tool tool = tools.stream()
                    .filter(candidate -> candidate.name().equals(name))
                    .findFirst()
                    .orElseThrow(() -> new Refusal("there is no tool with this name", "Use one of the tools of this server."));
            return new ToolResult(tool.action().apply(Arguments.check(tool.parameters(), arguments)), false);
        } catch (Refusal e) {
            return new ToolResult("refused: " + e.reason() + "\nhint: " + e.hint(), true);
        } catch (BuildServiceException e) {
            System.err.println("build service: " + e.getMessage());
            return new ToolResult("the build did not run. This is not caused by your change.", true);
        } catch (RuntimeException e) {
            // Only the type and the place: a message can have source code in it.
            StackTraceElement[] stack = e.getStackTrace();
            System.err.println("error in a tool: " + e.getClass().getName() + (stack.length == 0 ? "" : " at " + stack[0]));
            return new ToolResult("the tool failed. This is not caused by your change.", true);
        }
    }

    /** Waits for a patch that is being written, but not for a build. */
    public void close() {
        builds.close();
        synchronized (this) {
            closed = true;
        }
    }

    /** Describes every tool: its name, what the agent reads about it, its parameters and what it does. */
    private List<Tool> define() {
        return List.of(
                new Tool("list_files", "Lists the files of the application, without build output.",
                        List.of(Parameter.optionalText("path", MAX_PATH, "Directory, relative to the workspace. Default: all of it.")),
                        this::listFiles),
                new Tool("read_file", "Reads a text file. Each line starts with its number and a tab, which are not part of the file.",
                        List.of(
                                Parameter.text("path", MAX_PATH, "File, relative to the workspace."),
                                Parameter.optionalNumber("offset", MAX_LINE_NUMBER, "First line to read. Default: 1."),
                                Parameter.optionalNumber("limit", MAX_LINES, "How many lines. Default: " + DEFAULT_LINES + ".")),
                        this::readFile),
                new Tool("search_code", "Finds a literal text in the files, with capitals as written. Not a regular expression.",
                        List.of(
                                Parameter.text("text", 200, "Text to find, inside one line."),
                                Parameter.optionalText("path", MAX_PATH, "Directory or file to search. Default: all of the workspace.")),
                        this::searchCode),
                new Tool("apply_patch", "Applies a unified diff, as a whole or not at all. Up to 10 files and 400 changed lines. "
                        + "Refuses protected paths and any change that weakens the tests.",
                        List.of(Parameter.text("unified_diff", DiffParser.MAX_CHARACTERS, "The diff, as `git diff` prints it.")),
                        arguments -> patches.apply(arguments.text("unified_diff"))),
                new Tool("run_build", "Compiles the application and its tests in the sandbox. Returns a short summary.",
                        List.of(), arguments -> BuildReport.of(BuildKind.RUN_BUILD, builds.run(BuildKind.RUN_BUILD, ""))),
                new Tool("run_tests", "Runs the tests in the sandbox. Returns the counts and the first failures.",
                        List.of(Parameter.optionalText("filter", 200, "Test classes or methods as in `mvn -Dtest`, "
                                + "for example `OrderTest#total*,Web*`. Default: all tests.")),
                        this::runTests),
                new Tool("lookup_migration_note", "Returns a note about a breaking change, with its official source. Keys: "
                        + String.join(", ", notes.keys()) + ".",
                        List.of(Parameter.text("key", 40, "Key of the note.")),
                        this::lookupNote));
    }

    /** `list_files`: the paths, one per line, up to a limit. */
    private String listFiles(Arguments arguments) {
        List<String> files = workspace.files(arguments.text("path"));
        String list = files.stream().limit(MAX_FILES_LISTED).collect(Collectors.joining("\n"));
        int more = files.size() - MAX_FILES_LISTED;
        return more <= 0 ? list : list + "\n(%d more files, give a longer path)".formatted(more);
    }

    /** `read_file`: a range of numbered lines, cut at a size that fits in one answer. */
    private String readFile(Arguments arguments) {
        String path = arguments.text("path");
        byte[] bytes = workspace.read(path)
                .orElseThrow(() -> new Refusal("there is no " + path, "Check the path with list_files."));
        List<String> lines = Text.decode(bytes)
                .orElseThrow(() -> new Refusal(path + " is a binary file", "Only text files can be read."))
                .content().lines().toList();
        int first = arguments.number("offset", 1);
        if (lines.isEmpty()) {
            return path + " is empty";
        }
        if (first > lines.size()) {
            throw new Refusal("%s has only %d lines".formatted(path, lines.size()), "Use a smaller offset.");
        }
        StringBuilder text = new StringBuilder();
        int last = first - 1;
        int end = Math.min(lines.size(), first - 1 + arguments.number("limit", DEFAULT_LINES));
        while (last < end && (last < first || text.length() + lines.get(last).length() < MAX_RESULT_CHARACTERS)) {
            text.append('\n').append(last + 1).append('\t').append(lines.get(last));
            last++;
        }
        return "%s, lines %d to %d of %d".formatted(path, first, last, lines.size()) + text;
    }

    /** `search_code`: the lines with this text, with their file and number. */
    private String searchCode(Arguments arguments) {
        List<Workspace.Match> matches = workspace.search(arguments.text("text"), arguments.text("path"), MAX_MATCHES + 1);
        if (matches.isEmpty()) {
            return "nothing found";
        }
        String text = matches.stream()
                .limit(MAX_MATCHES)
                .map(match -> match.path() + ":" + match.line() + ": " + match.text())
                .collect(Collectors.joining("\n"));
        return matches.size() <= MAX_MATCHES ? text
                : text + "\n(only the first %d are shown, search for something more precise)".formatted(MAX_MATCHES);
    }

    /** `run_tests`: checks the filter, runs the tests in the sandbox and sums up the result. */
    private String runTests(Arguments arguments) {
        String filter = arguments.text("filter");
        if (!filter.isEmpty() && !TEST_FILTER.matcher(filter).matches()) {
            throw new Refusal("the filter is not valid", "Use class names with `*`, `#method`, `+` and `,` only.");
        }
        return BuildReport.of(BuildKind.RUN_TESTS, builds.run(BuildKind.RUN_TESTS, filter));
    }

    /** `lookup_migration_note`: the text of a note and its sources. */
    private String lookupNote(Arguments arguments) {
        MigrationNotes.Note note = notes.find(arguments.text("key"))
                .orElseThrow(() -> new Refusal("there is no note with this key", "The keys are: " + String.join(", ", notes.keys()) + "."));
        return note.title() + "\n" + note.text() + "\nsource: " + String.join("\nsource: ", note.sources());
    }
}
