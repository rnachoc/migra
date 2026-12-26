package io.github.rnachoc.migra.toolserver.job;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * What is worth knowing from the output of Maven. The output itself never goes to the agent.
 *
 * @param compileErrors each one with its place, once
 * @param missingArtifacts what the Maven gate refused or Maven Central does not have
 * @param otherErrors the rest of the error lines, without the general advice of Maven
 * @author Ignacio Rodriguez Caro
 */
record BuildLog(List<String> compileErrors, List<String> missingArtifacts, List<String> otherErrors) {

    private static final Pattern COMPILE_ERROR =
            Pattern.compile("\\[ERROR] (?:/workspace/)?(\\S.*\\.java):\\[(\\d+),(\\d+)] (.*)");
    private static final Pattern SYMBOL = Pattern.compile("(?:\\[ERROR] )?\\s+symbol:\\s+(.*)");
    private static final Pattern MISSING_ARTIFACT =
            Pattern.compile("Could not (?:transfer|find) artifact ([\\w.$:-]+) (?:from|in)\\b");
    private static final Pattern ADVICE = Pattern.compile(
            "(?:To see the full stack trace|Re-run Maven using|For more information about|After correcting the problems|\\[Help |-> \\[Help ).*|");
    /** The address of the Maven gate has the token of the run in its path. */
    private static final Pattern GATE_TOKEN = Pattern.compile("(http://maven-gate:\\d+/)[^/\\s)]+");
    /** Enough to say how many there are without keeping all of them. */
    private static final int MAX_KEPT = 1_000;

    /** Reads the log line by line, because it can have several megabytes. */
    static BuildLog read(Path log) {
        // By line and column: Maven prints an error twice, and one line can have two errors with the same text.
        Map<String, String> compileErrors = new LinkedHashMap<>();
        Set<String> missing = new LinkedHashSet<>();
        Set<String> others = new LinkedHashSet<>();
        try (BufferedReader lines = new BufferedReader(new InputStreamReader(Files.newInputStream(log), StandardCharsets.UTF_8))) {
            String place = null;
            String text = "";
            for (String line = lines.readLine(); line != null; line = lines.readLine()) {
                Matcher error = COMPILE_ERROR.matcher(line);
                Matcher symbol = SYMBOL.matcher(line);
                Matcher artifact = MISSING_ARTIFACT.matcher(line);
                if (error.matches() && compileErrors.size() < MAX_KEPT) {
                    text = error.group(1) + ":" + error.group(2) + ": " + error.group(4);
                    place = text + "@" + error.group(3);
                    compileErrors.putIfAbsent(place, text);
                } else if (place != null && symbol.matches()) {
                    compileErrors.put(place, text + " (" + symbol.group(1).strip() + ")");
                    place = null;
                } else if (line.startsWith("[ERROR]")) {
                    place = null;
                    if (artifact.find() && missing.size() < MAX_KEPT) {
                        missing.add(artifact.group(1));
                    }
                    String message = line.substring("[ERROR]".length()).strip();
                    if (!ADVICE.matcher(message).matches() && others.size() < MAX_KEPT) {
                        others.add(GATE_TOKEN.matcher(message).replaceAll("$1..."));
                    }
                }
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return new BuildLog(compileErrors.values().stream().distinct().toList(), List.copyOf(missing), List.copyOf(others));
    }
}
