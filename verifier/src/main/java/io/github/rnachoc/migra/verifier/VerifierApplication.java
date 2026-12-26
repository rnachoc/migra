package io.github.rnachoc.migra.verifier;

import io.github.rnachoc.migra.verifier.compare.AnswerComparator;
import io.github.rnachoc.migra.verifier.compare.ReplayReport;
import io.github.rnachoc.migra.verifier.compare.Rules;
import io.github.rnachoc.migra.verifier.compare.Stability;
import io.github.rnachoc.migra.verifier.endpoint.Endpoint;
import io.github.rnachoc.migra.verifier.endpoint.EndpointReader;
import io.github.rnachoc.migra.verifier.explore.Coverage;
import io.github.rnachoc.migra.verifier.explore.Explorer;
import io.github.rnachoc.migra.verifier.explore.ScenarioFile;
import io.github.rnachoc.migra.verifier.traffic.Exchange;
import io.github.rnachoc.migra.verifier.traffic.HttpSender;
import io.github.rnachoc.migra.verifier.traffic.Recording;
import io.github.rnachoc.migra.verifier.traffic.Request;
import io.github.rnachoc.migra.verifier.traffic.Users;
import java.io.PrintStream;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Stream;

/**
 * The entry point: records the HTTP traffic of the legacy application, checks that it is repeatable, and compares a new
 * version with it. The commands for the characterization tests are in {@link CharacterizationCommands}.
 *
 * <pre>
 * explore  --classes DIRS --base-url URL --ready PATH [--users FILE] [--requests FILE] --recording OUT --coverage OUT
 * replay   --recording FILE --base-url URL --ready PATH [--users FILE] --out OUT
 * baseline --recording FILE --replays FILES --rules FILE --out OUT
 * latency  --recording FILE --base-url URL --ready PATH [--users FILE] --out OUT
 * compare  --baseline FILE --replay FILE --rules FILE --out OUT
 * </pre>
 *
 * <p>Lists have commas between their elements. The first two commands and {@code latency} need a running application with
 * its initial data. The others only read files.
 *
 * @author Ignacio Rodriguez Caro
 */
public final class VerifierApplication {

    /** The new version answers something in another way. */
    static final int DIFFERENT = 1;
    /** The check could not be done. */
    static final int FAILED = 2;
    /** The JVM compiles the code that runs often. Without these rounds, the first version to do so would look slower. */
    private static final int WARM_UP_ROUNDS = 15;
    private static final int ROUNDS = 11;
    private static final Duration START_LIMIT = Duration.ofMinutes(3);

    /** Not meant to be created. */
    private VerifierApplication() {
    }

    /** Runs one command and ends with its status. */
    public static void main(String[] arguments) {
        System.exit(run(arguments, System.out, System.err));
    }

    /** Runs one command. Returns 0, {@link #DIFFERENT} or {@link #FAILED}. */
    static int run(String[] arguments, PrintStream out, PrintStream err) {
        try {
            Map<String, String> options = options(arguments);
            return switch (arguments[0]) {
                case "explore" -> explore(options, out);
                case "replay" -> replay(options, out);
                case "baseline" -> baseline(options, out);
                case "latency" -> latency(options, out);
                case "compare" -> compare(options, out);
                case "passed", "select", "score" -> CharacterizationCommands.run(arguments[0], options, out);
                default -> throw new VerifierException("unknown command: " + arguments[0]);
            };
        } catch (VerifierException e) {
            err.println("verifier: " + e.getMessage());
            return FAILED;
        } catch (RuntimeException | Error e) {
            // Without this, the JVM would end with 1, which means that the check worked and found a difference.
            err.println("verifier: unexpected error");
            e.printStackTrace(err);
            return FAILED;
        }
    }

    /** Reads {@code --name value} pairs. */
    private static Map<String, String> options(String[] arguments) {
        if (arguments.length % 2 != 1) {
            throw new VerifierException("usage: explore|replay|baseline|latency|compare|passed|select|score --name value ...");
        }
        Map<String, String> options = new TreeMap<>();
        for (int i = 1; i < arguments.length; i += 2) {
            if (!arguments[i].startsWith("--") || options.put(arguments[i].substring(2), arguments[i + 1]) != null) {
                throw new VerifierException("not an option, or twice the same: " + arguments[i]);
            }
        }
        return options;
    }

    /** Returns an option that has to be there. */
    static String required(Map<String, String> options, String name) {
        String value = options.get(name);
        if (value == null) {
            throw new VerifierException("the option --" + name + " is missing");
        }
        return value;
    }

    /** Returns an option that is a list of files. */
    static List<Path> paths(Map<String, String> options, String name) {
        return Stream.of(required(options, name).split(",")).map(Path::of).toList();
    }

    /** Reads the users, if the application has them. */
    private static Users users(Map<String, String> options) {
        return options.containsKey("users") ? Users.read(Path.of(options.get("users"))) : Users.none();
    }

    /** Makes a scenario by using the application, and records its answers. */
    private static int explore(Map<String, String> options, PrintStream out) {
        List<Endpoint> endpoints = new EndpointReader().read(paths(options, "classes"));
        List<Request> handWritten = options.containsKey("requests")
                ? ScenarioFile.read(Path.of(options.get("requests"))) : List.of();
        Users users = users(options);
        List<Exchange> exchanges;
        try (HttpSender sender = new HttpSender(required(options, "base-url"), users)) {
            sender.waitUntilReady(required(options, "ready"), START_LIMIT);
            exchanges = new Explorer(sender, endpoints, users.names()).explore(handWritten);
        }
        Recording.write(Path.of(required(options, "recording")), exchanges);
        Coverage coverage = Coverage.of(endpoints, exchanges);
        JsonFiles.write(Path.of(required(options, "coverage")), coverage);
        out.printf("recorded %d requests: %d of %d operations with a success%n", exchanges.size(), coverage.covered(),
                coverage.total());
        coverage.operations().stream().filter(operation -> !operation.covered())
                .forEach(operation -> out.printf("no success: %s %s%n", operation.method(), operation.path()));
        if (coverage.covered() == 0) {
            throw new VerifierException("no operation had a success, so there is no behavior to compare");
        }
        return 0;
    }

    /** Sends the requests of a recording again, in the same order, and records the answers. */
    private static int replay(Map<String, String> options, PrintStream out) {
        List<Exchange> recording = Recording.read(Path.of(required(options, "recording")));
        List<Exchange> answers;
        try (HttpSender sender = new HttpSender(required(options, "base-url"), users(options))) {
            sender.waitUntilReady(required(options, "ready"), START_LIMIT);
            answers = recording.stream().map(Exchange::request)
                    .map(request -> new Exchange(request, sender.send(request), null)).toList();
        }
        Recording.write(Path.of(required(options, "out")), answers);
        out.printf("replayed %d requests%n", answers.size());
        return 0;
    }

    /** Marks what the legacy application does not always answer in the same way. */
    private static int baseline(Map<String, String> options, PrintStream out) {
        List<List<Exchange>> replays = paths(options, "replays").stream().map(Recording::read).toList();
        AnswerComparator comparator = new AnswerComparator(Rules.read(Path.of(required(options, "rules"))));
        List<Exchange> baseline = Stability.check(Recording.read(Path.of(required(options, "recording"))), replays,
                comparator);
        Recording.write(Path.of(required(options, "out")), baseline);
        List<Exchange> unstable = baseline.stream().filter(exchange -> exchange.unstable() != null).toList();
        out.printf("%d of %d requests got the same answer in %d of %d replays%n", baseline.size() - unstable.size(),
                baseline.size(), replays.size(), replays.size());
        unstable.forEach(exchange -> out.printf("unstable: %s %s %s (%s)%n", exchange.request().id(),
                exchange.request().method(), exchange.request().path(), exchange.unstable()));
        return 0;
    }

    /** Measures how long the application needs for the reads of a recording. */
    private static int latency(Map<String, String> options, PrintStream out) {
        List<Exchange> recording = Recording.read(Path.of(required(options, "recording")));
        Latency latency;
        try (HttpSender sender = new HttpSender(required(options, "base-url"), users(options))) {
            sender.waitUntilReady(required(options, "ready"), START_LIMIT);
            latency = Latency.measure(recording, sender, WARM_UP_ROUNDS, ROUNDS, System::nanoTime);
        }
        JsonFiles.write(Path.of(required(options, "out")), latency);
        out.printf("measured %d reads in %d rounds%n", latency.reads(), latency.rounds());
        return 0;
    }

    /** Compares a new version with the baseline. */
    private static int compare(Map<String, String> options, PrintStream out) {
        ReplayReport report = ReplayReport.of(Recording.read(Path.of(required(options, "baseline"))),
                Recording.read(Path.of(required(options, "replay"))), Rules.read(Path.of(required(options, "rules"))));
        JsonFiles.write(Path.of(required(options, "out")), report);
        out.printf("compared %d of %d requests: %d different%n", report.compared(), report.requests(), report.different());
        report.differences().forEach(it -> out.printf("different: %s %s %s (%s)%n", it.id(), it.method(), it.path(),
                it.differences().getFirst().where()));
        return report.different() == 0 ? 0 : DIFFERENT;
    }
}
