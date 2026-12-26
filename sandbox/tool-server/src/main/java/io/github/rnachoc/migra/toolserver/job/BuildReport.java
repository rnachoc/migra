package io.github.rnachoc.migra.toolserver.job;

import io.github.rnachoc.migra.toolserver.job.TestReports.Failure;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * The short text about a build that the agent gets.
 *
 * @author Ignacio Rodriguez Caro
 */
public final class BuildReport {

    private static final int MAX_FAILURES = 10;
    private static final int MAX_COMPILE_ERRORS = 20;
    private static final int MAX_ARTIFACTS = 10;
    private static final int MAX_OTHER_ERRORS = 10;
    private static final int MAX_TEXT = 300;
    private static final Pattern BLANKS = Pattern.compile("[\\s\\p{Cntrl}]+");

    /** Not used: this class only has static methods. */
    private BuildReport() {}

    /** Writes the report of a finished build: result, time, tests and the errors that explain it. */
    public static String of(BuildKind kind, BuildResult result) {
        BuildLog log = result.exitCode() == 0 ? new BuildLog(List.of(), List.of(), List.of()) : BuildLog.read(result.log());
        TestReports tests = kind == BuildKind.RUN_TESTS
                ? TestReports.read(result.directory())
                : new TestReports(0, 0, 0, List.of(), 0);

        List<String> lines = new ArrayList<>();
        lines.add("result: " + verdict(kind, result.exitCode(), tests));
        lines.add("seconds: " + result.seconds());
        addTests(lines, tests);
        addCompileErrors(lines, log.compileErrors());
        if (!log.missingArtifacts().isEmpty()) {
            lines.add("artifacts that are not available: " + String.join(", ", first(log.missingArtifacts(), MAX_ARTIFACTS)));
            lines.add("Only the artifacts of the allowlist can be downloaded. Use other versions, or leave them out.");
        }
        boolean explained = !log.compileErrors().isEmpty() || !log.missingArtifacts().isEmpty() || !tests.failures().isEmpty();
        if (!explained && !log.otherErrors().isEmpty()) {
            lines.add("errors:");
            // Indented, because a test can print an error line that reads like a line of this report.
            first(log.otherErrors(), MAX_OTHER_ERRORS).forEach(error -> lines.add("  " + error));
        }
        return String.join("\n", lines);
    }

    /** Says in a few words how the build ended. The special exit codes are those of sandbox/run.sh. */
    private static String verdict(BuildKind kind, int exitCode, TestReports tests) {
        return switch (exitCode) {
            case 0 -> kind == BuildKind.RUN_TESTS && tests.run() == 0
                    ? "NO TESTS RAN (the build worked, but the filter matches nothing or the tests write no reports)"
                    : "OK";
            case 122 -> "STOPPED at the disk limit";
            case 124 -> "STOPPED at the time limit";
            case 137 -> "STOPPED, probably at the memory limit";
            default -> "FAILED (exit " + exitCode + ")";
        };
    }

    /** Adds the counts and the first failed tests, with equal messages together. */
    private static void addTests(List<String> lines, TestReports tests) {
        if (tests.run() > 0) {
            lines.add("tests: %d run, %d failed, %d skipped".formatted(tests.run(), tests.failed(), tests.skipped()));
        }
        if (tests.unreadable() > 0) {
            lines.add("reports that cannot be read: " + tests.unreadable());
        }
        // One broken context can fail every test of a class with the same message.
        Map<String, List<Failure>> byMessage = new LinkedHashMap<>();
        tests.failures().forEach(failure -> byMessage
                .computeIfAbsent(shorten(failure.message()) + shorten(failure.rootCause()), message -> new ArrayList<>())
                .add(failure));
        int shown = 0;
        for (List<Failure> failures : byMessage.values().stream().limit(MAX_FAILURES).toList()) {
            Failure failure = failures.getFirst();
            String more = failures.size() == 1 ? "" : " (and %d more with this message)".formatted(failures.size() - 1);
            lines.add(shorten(failure.test()) + ": " + shorten(failure.message()) + more);
            if (!failure.place().isEmpty()) {
                lines.add("  at " + shorten(failure.place()));
            }
            if (!failure.rootCause().isEmpty()) {
                lines.add("  caused by " + shorten(failure.rootCause()));
            }
            shown += failures.size();
        }
        if (shown < tests.failed()) {
            lines.add("(%d more failed tests)".formatted(tests.failed() - shown));
        }
    }

    /** Adds how many compile errors there are, and the first of them. */
    private static void addCompileErrors(List<String> lines, List<String> errors) {
        if (!errors.isEmpty()) {
            lines.add("compile errors: " + errors.size());
            lines.addAll(first(errors, MAX_COMPILE_ERRORS));
        }
    }

    /** Returns the first texts, shortened, and a last line that says how many more there are. */
    private static List<String> first(List<String> texts, int limit) {
        List<String> shown = new ArrayList<>(texts.stream().limit(limit).map(BuildReport::shorten).toList());
        if (texts.size() > limit) {
            shown.add("(%d more)".formatted(texts.size() - limit));
        }
        return shown;
    }

    /** One line, so that a message cannot look like another part of this report. */
    private static String shorten(String text) {
        String line = BLANKS.matcher(text).replaceAll(" ").strip();
        return line.length() <= MAX_TEXT ? line : line.substring(0, MAX_TEXT) + "...";
    }
}
