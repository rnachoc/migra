package io.github.rnachoc.migra.rewrite;

import io.github.rnachoc.migra.rewrite.cve.Advisories;
import io.github.rnachoc.migra.rewrite.cve.OsvScanner;
import io.github.rnachoc.migra.rewrite.inspect.Analyzer;
import io.github.rnachoc.migra.rewrite.plan.PlanBuilder;
import io.github.rnachoc.migra.rewrite.project.AppModule;
import io.github.rnachoc.migra.rewrite.project.Coordinates;
import io.github.rnachoc.migra.rewrite.project.Dependency;
import io.github.rnachoc.migra.rewrite.project.ProjectReader;
import io.github.rnachoc.migra.rewrite.report.Inventory;
import io.github.rnachoc.migra.rewrite.report.JsonFiles;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * The command line of this module. {@code rewrite-worker/analyze.sh} calls the analyzer twice, inside a sandbox without
 * network: once for the list of libraries, and again when OSV-Scanner has looked at them. The other commands belong to
 * the recipes, see {@link RecipeCommands}.
 *
 * @author Ignacio Rodriguez Caro
 */
public final class AnalyzerApplication {

    /** Where the sandbox of the build mounted the application (sandbox/run.sh). */
    private static final String BUILD_ROOT = "/workspace";
    private static final String USAGE = """
            usage: packages <app-dir> <packages-file>
                   report <app-dir> <maven-repository> <osv-report> <database-sha256> <output-dir>""";

    /** Not meant to be created. */
    private AnalyzerApplication() {
    }

    /** Runs one command. Ends with status 2 and the reason when the application cannot be analyzed. */
    public static void main(String[] arguments) {
        try {
            run(List.of(arguments));
        } catch (AnalysisException e) {
            System.err.println("analyzer: " + e.getMessage());
            System.exit(2);
        }
    }

    /** Reads the arguments and runs the command they name. */
    static void run(List<String> arguments) {
        if (arguments.size() == 3 && "packages".equals(arguments.getFirst())) {
            packages(Path.of(arguments.get(1)), Path.of(arguments.get(2)));
        } else if (arguments.size() == 6 && "report".equals(arguments.getFirst())) {
            report(Path.of(arguments.get(1)), Path.of(arguments.get(2)), Path.of(arguments.get(3)), arguments.get(4),
                    Path.of(arguments.get(5)));
        } else if (!new RecipeCommands(BUILD_ROOT, System.out).run(arguments)) {
            throw new AnalysisException(USAGE + "\n       " + RecipeCommands.USAGE);
        }
    }

    /** Writes the libraries of the application in the format that OSV-Scanner reads. */
    private static void packages(Path app, Path output) {
        List<AppModule> modules = new ProjectReader(app, BUILD_ROOT).read();
        Set<String> own = modules.stream().map(AppModule::key).collect(Collectors.toSet());
        List<Coordinates> libraries = modules.stream().flatMap(module -> module.dependencies().stream())
                .map(Dependency::coordinates).filter(library -> !own.contains(library.key())).toList();
        new OsvScanner().writePackages(output, libraries);
    }

    /** Writes the inventory and the plan. */
    private static void report(Path app, Path repository, Path osvReport, String database, Path output) {
        Advisories advisories = new OsvScanner().readReport(osvReport, database);
        Inventory inventory = new Analyzer(repository).analyze(new ProjectReader(app, BUILD_ROOT).read(), advisories);
        JsonFiles json = new JsonFiles();
        json.write(output.resolve("inventory.json"), inventory);
        json.write(output.resolve("plan.json"), new PlanBuilder().build(inventory));
    }
}
