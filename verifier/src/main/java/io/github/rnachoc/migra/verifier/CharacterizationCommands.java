package io.github.rnachoc.migra.verifier;

import static io.github.rnachoc.migra.verifier.VerifierApplication.paths;
import static io.github.rnachoc.migra.verifier.VerifierApplication.required;

import io.github.rnachoc.migra.verifier.characterize.CharacterizationReport;
import io.github.rnachoc.migra.verifier.characterize.MutationReport;
import io.github.rnachoc.migra.verifier.characterize.Selection;
import io.github.rnachoc.migra.verifier.characterize.TestRuns;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

/**
 * Decides which proposed tests stay. These commands only read files, and never run a test.
 *
 * <pre>
 * passed --runs FILES --tests FILE [--max-millis N] --out OUT
 * select --mutations FILE --tests FILE --out OUT
 * score  --proposed FILE --compiled FILE --stable FILE --kept FILE --slow FILE --before FILE --after FILE --out OUT
 * </pre>
 *
 * @author Ignacio Rodriguez Caro
 */
final class CharacterizationCommands {

    /** Not meant to be created. */
    private CharacterizationCommands() {
    }

    /** Runs one of the commands. */
    static int run(String command, Map<String, String> options, PrintStream out) {
        switch (command) {
            case "passed" -> passed(options, out);
            case "select" -> select(options, out);
            default -> score(options, out);
        }
        return 0;
    }

    /** Keeps the test classes that passed in every run and, if there is a limit, in time. */
    private static void passed(Map<String, String> options, PrintStream out) {
        TestRuns runs = TestRuns.read(paths(options, "runs"));
        long limit = Long.parseLong(options.getOrDefault("max-millis", String.valueOf(Long.MAX_VALUE)));
        List<String> tests = lines(options, "tests");
        List<String> passed = tests.stream().filter(test -> runs.isStable(test) && runs.slowest(test) <= limit).toList();
        write(options, passed);
        out.printf("%d of %d test classes passed%n", passed.size(), tests.size());
    }

    /** Keeps the test classes that raise the mutation score. */
    private static void select(Map<String, String> options, PrintStream out) {
        List<String> tests = lines(options, "tests");
        Map<String, Integer> chosen = Selection.choose(MutationReport.read(Path.of(required(options, "mutations"))), tests);
        write(options, chosen.entrySet().stream().map(entry -> entry.getKey() + "\t" + entry.getValue()).toList());
        out.printf("%d of %d test classes raise the mutation score%n", chosen.size(), tests.size());
    }

    /** Writes the final report. It fails if the kept tests did not raise the score in a run of their own. */
    private static void score(Map<String, String> options, PrintStream out) {
        int kept = lines(options, "kept").size();
        CharacterizationReport report = CharacterizationReport.of(lines(options, "proposed").size(),
                lines(options, "compiled").size(), lines(options, "stable").size(), kept, lines(options, "slow").size(),
                MutationReport.read(Path.of(required(options, "before"))),
                MutationReport.read(Path.of(required(options, "after"))));
        JsonFiles.write(Path.of(required(options, "out")), report);
        out.printf("mutation score: %s%% before (%d of %d), %s%% after (%d of %d)%n", report.before().percent(),
                report.before().detected(), report.before().mutants(), report.after().percent(), report.after().detected(),
                report.after().mutants());
        if (kept > 0 && report.after().detected() <= report.before().detected()) {
            throw new VerifierException("the kept tests did not raise the mutation score");
        }
    }

    /** Reads a list of names. */
    private static List<String> lines(Map<String, String> options, String name) {
        Path file = Path.of(required(options, name));
        try {
            return Files.readAllLines(file).stream().filter(line -> !line.isBlank()).toList();
        } catch (IOException e) {
            throw new VerifierException("cannot read " + file, e);
        }
    }

    /** Writes the result of a command. */
    private static void write(Map<String, String> options, List<String> lines) {
        Path file = Path.of(required(options, "out"));
        try {
            Files.write(file, lines);
        } catch (IOException e) {
            throw new VerifierException("cannot write " + file, e);
        }
    }
}
