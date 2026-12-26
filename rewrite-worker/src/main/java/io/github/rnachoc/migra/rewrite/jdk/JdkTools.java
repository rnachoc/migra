package io.github.rnachoc.migra.rewrite.jdk;

import io.github.rnachoc.migra.rewrite.AnalysisException;
import java.io.File;
import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.spi.ToolProvider;
import java.util.stream.Collectors;

/**
 * Runs {@code jdeps} and {@code jdeprscan} of the JDK that runs the analyzer over compiled classes.
 *
 * @author Ignacio Rodriguez Caro
 */
public final class JdkTools {

    private static final Pattern INTERNAL_API = Pattern.compile("^\\s+(\\S+)\\s+->\\s+(\\S+)\\s+(JDK .+?)\\s*$");
    private static final Pattern DEPRECATED = Pattern.compile("^(?:class|interface) (\\S+) .*\\bdeprecated "
            + "(?:parameter |return )?\\S+ (\\S+)(?: \\(forRemoval=true\\))?$");
    /** A class that is not on the class path, or that lacks a method. That is normal for optional libraries. */
    private static final Pattern NOT_FOUND = Pattern.compile("^error: cannot (?:find class|resolve Methodref) "
            + "([^\\s.]+)(?:\\.\\S+)?$");
    /** This module is there on purpose for old code: what it exports still compiles and runs. */
    private static final String STILL_EXPORTED = "(jdk.unsupported)";

    /**
     * A use of an API that one of the tools reports.
     *
     * @param user binary name of the class of the application
     * @param api  the JDK class, or {@code class.member(descriptor)}
     */
    public record ApiUse(String user, String api) {
    }

    /**
     * What {@code jdeprscan} says about a directory.
     *
     * @param notFound classes that it needed and did not find, so it could not check their uses
     */
    public record Deprecations(List<ApiUse> uses, List<String> notFound) {
    }

    /** Returns the uses of JDK classes that were never public API, and that later releases hide or do not have. */
    public List<ApiUse> internalApis(Path classes) {
        ToolProvider jdeps = ToolProvider.findFirst("jdeps")
                .orElseThrow(() -> new IllegalStateException("this JDK has no jdeps"));
        StringWriter output = new StringWriter();
        PrintWriter writer = new PrintWriter(output);
        int status = jdeps.run(writer, writer, "--jdk-internals", "--ignore-missing-deps", classes.toString());
        if (status != 0) {
            throw new AnalysisException("jdeps ended with status " + status);
        }
        return parseInternalApis(output.toString());
    }

    /** Reads the output of {@code jdeps --jdk-internals}. */
    static List<ApiUse> parseInternalApis(String output) {
        return output.lines().map(INTERNAL_API::matcher).filter(Matcher::matches)
                .filter(line -> !line.group(3).endsWith(STILL_EXPORTED))
                .map(line -> new ApiUse(line.group(1), line.group(2))).distinct().toList();
    }

    /** Returns the uses of APIs that the last target release has marked for removal. */
    public Deprecations deprecatedForRemoval(Path classes, List<Path> classpath) {
        List<String> command = new ArrayList<>(List.of(Path.of(System.getProperty("java.home"), "bin", "jdeprscan").toString(),
                "--for-removal", "--release", String.valueOf(JdkReleases.TARGETS.getLast())));
        if (!classpath.isEmpty()) {
            command.add("--class-path");
            command.add(classpath.stream().map(Path::toString).collect(Collectors.joining(File.pathSeparator)));
        }
        command.add(classes.toString());
        try {
            // A file and not a pipe, so that a long output cannot block the tool.
            Path output = Files.createTempFile("jdeprscan", ".txt");
            try {
                // The status is 1 as soon as one class is missing, which is normal here.
                int status = new ProcessBuilder(command).redirectErrorStream(true).redirectOutput(output.toFile())
                        .start().waitFor();
                if (status > 1) {
                    throw new AnalysisException("jdeprscan ended with status " + status);
                }
                return parseDeprecated(Files.readString(output, StandardCharsets.UTF_8));
            } finally {
                Files.deleteIfExists(output);
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    /** Reads the output of {@code jdeprscan}. A line it cannot read is an error, so that no finding is lost. */
    static Deprecations parseDeprecated(String output) {
        if (output.lines().noneMatch(JdkTools::isHeader)) {
            throw new AnalysisException("jdeprscan did not run: " + output.lines().findFirst().orElse("no output"));
        }
        List<ApiUse> uses = new ArrayList<>();
        List<String> notFound = new ArrayList<>();
        for (String line : output.lines().filter(line -> !line.isBlank() && !isHeader(line)).toList()) {
            Matcher missing = NOT_FOUND.matcher(line);
            if (missing.matches()) {
                notFound.add(missing.group(1).replace('/', '.'));
                continue;
            }
            Matcher matcher = DEPRECATED.matcher(line);
            if (!matcher.matches()) {
                throw new AnalysisException("unknown line of jdeprscan: " + line);
            }
            String api = matcher.group(2).replace("::", ".");
            int parenthesis = api.indexOf('(');
            String name = parenthesis < 0 ? api : api.substring(0, parenthesis);
            uses.add(new ApiUse(matcher.group(1).replace('/', '.'), name.replace('/', '.')));
        }
        return new Deprecations(uses.stream().distinct().toList(), notFound.stream().distinct().sorted().toList());
    }

    /** Says whether a line names what the tool is about to scan. */
    private static boolean isHeader(String line) {
        return line.startsWith("Directory ") || line.startsWith("Jar file ");
    }
}
