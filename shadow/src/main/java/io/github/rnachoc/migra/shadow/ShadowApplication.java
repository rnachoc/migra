package io.github.rnachoc.migra.shadow;

import io.github.rnachoc.migra.verifier.VerifierException;
import io.github.rnachoc.migra.verifier.compare.AnswerComparator;
import io.github.rnachoc.migra.verifier.compare.Rules;
import io.github.rnachoc.migra.verifier.endpoint.EndpointReader;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Stream;

/**
 * Starts the proxy in front of the two versions (ADR 0019).
 *
 * @author Ignacio Rodriguez Caro
 */
public final class ShadowApplication {

    private static final String USAGE = "usage: --legacy URL --candidate URL --classes DIR,... --rules FILE --kafka SERVERS "
            + "--divergences FILE [--topic migra.shadow.divergences] [--port 8080] [--report-port 9090]";
    private static final Duration LEGACY_TIMEOUT = Duration.ofMinutes(5);
    private static final Duration CANDIDATE_TIMEOUT = Duration.ofSeconds(30);
    private static final int MAX_BODY = 1_048_576;
    private static final long MAX_QUEUE = 128L * MAX_BODY;

    /** Not meant to be created. */
    private ShadowApplication() {
    }

    /** Starts the proxy and leaves it running, or ends with 2 and the reason. */
    public static void main(String[] arguments) {
        try {
            start(options(arguments));
        } catch (ShadowException | VerifierException e) {
            System.err.println("shadow: " + e.getMessage());
            System.exit(2);
        }
    }

    /** Connects all the parts. */
    private static void start(Map<String, String> options) {
        List<Path> classes = Stream.of(required(options, "classes").split(",")).map(Path::of).toList();
        Operations operations = new Operations(new EndpointReader().read(classes));
        if (operations.names().isEmpty()) {
            throw new ShadowException("the classes of the old version have no operation");
        }
        Upstream legacy = new Upstream(required(options, "legacy"), LEGACY_TIMEOUT);
        Upstream candidate = new Upstream(required(options, "candidate"), CANDIDATE_TIMEOUT);
        KafkaPublisher publisher = KafkaPublisher.connect(required(options, "kafka"),
                options.getOrDefault("topic", KafkaPublisher.TOPIC));
        Mirror mirror = new Mirror(candidate, new AnswerComparator(Rules.read(Path.of(required(options, "rules")))),
                operations, publisher, new DivergenceFile(Path.of(required(options, "divergences"))), MAX_QUEUE);
        ShadowServer proxy = new ShadowServer(port(options, "port", 8080), "/",
                new ProxyHandler(legacy, mirror, MAX_BODY));
        ShadowServer report = new ShadowServer(port(options, "report-port", 9090), "/report",
                new ReportHandler(mirror, PromotionPolicy.DEFAULT));
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            proxy.close();
            report.close();
            mirror.close();
            publisher.close();
        }));
        System.out.println("shadow: ready, " + operations.names().size() + " operations");
    }

    /** Reads {@code --name value} pairs. */
    static Map<String, String> options(String[] arguments) {
        Map<String, String> options = new TreeMap<>();
        for (int i = 0; i < arguments.length; i += 2) {
            if (!arguments[i].startsWith("--") || i + 1 == arguments.length
                    || options.put(arguments[i].substring(2), arguments[i + 1]) != null) {
                throw new ShadowException(USAGE);
            }
        }
        return options;
    }

    /** Returns an option that has to be there. */
    private static String required(Map<String, String> options, String name) {
        String value = options.get(name);
        if (value == null) {
            throw new ShadowException(USAGE);
        }
        return value;
    }

    /** Returns a port, or a default. */
    private static int port(Map<String, String> options, String name, int usual) {
        try {
            return Integer.parseInt(options.getOrDefault(name, String.valueOf(usual)));
        } catch (NumberFormatException _) {
            throw new ShadowException(USAGE);
        }
    }
}
