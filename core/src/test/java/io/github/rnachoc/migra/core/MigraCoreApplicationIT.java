package io.github.rnachoc.migra.core;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.rnachoc.migra.core.audit.Sha256;
import io.github.rnachoc.migra.core.gate.GoodFacts;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.UUID;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Starts the application with a real PostgreSQL, Kafka and Temporal, which {@code core/test.sh} provides, and calls it
 * over HTTP. The test plays the part of the script that works on the code.
 *
 * @author Ignacio Rodriguez Caro
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class MigraCoreApplicationIT {

    private static final Duration PATIENCE = Duration.ofSeconds(60);
    private static final String GOOD = GoodFacts.ALL.entrySet().stream()
            .map(fact -> fact.getKey() + " " + fact.getValue() + "\n").collect(Collectors.joining());

    @TempDir
    private static Path directory;

    private final HttpClient http = HttpClient.newHttpClient();
    private final JsonMapper json = JsonMapper.builder().build();

    @Autowired
    private Environment environment;
    @Autowired
    private JdbcClient jdbc;

    /** Gives the application two keys and a plan with three steps. */
    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) throws IOException {
        Files.writeString(Files.createDirectories(directory.resolve("plans/app")).resolve("plan.json"), """
                {"steps":[
                {"id":"log4j-2","java_before":8,"java_after":8,"depends_on":[]},
                {"id":"java-time","java_before":8,"java_after":8,"depends_on":[]},
                {"id":"java-11","java_before":8,"java_after":11,"depends_on":[{"step":"java-time"}]}]}""");
        registry.add("migra.targets-dir", () -> directory.resolve("plans").toString());
        registry.add("migra.jobs-dir", () -> directory.resolve("jobs").toString());
        Files.writeString(Files.createDirectories(directory.resolve("console")).resolve("index.html"), "the console");
        registry.add("spring.web.resources.static-locations", () -> "file:" + directory.resolve("console") + "/");
        registry.add("migra.forge-url", () -> "http://localhost:3002/maintainer");
        registry.add("migra.jobs-pause", () -> "50ms");
        registry.add("migra.attempts-per-step", () -> "2");
        registry.add("migra.api-keys",
                () -> "reader:VIEWER:" + Sha256.hex("read") + ",ops:OPERATOR:" + Sha256.hex("operate"));
    }

    /** The status is JSON with the name and the phase, for anybody. */
    @Test
    void statusEndpointAnswersWithoutAKey() throws Exception {
        HttpResponse<String> response = call("GET", "/api/v1/status", null, null);

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.body()).contains("\"service\":\"migra-core\"").contains("\"phase\":9");
    }

    /** The service is healthy with its database. */
    @Test
    void healthEndpointIsUp() throws Exception {
        HttpResponse<String> response = call("GET", "/actuator/health", null, null);

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.body()).contains("\"status\":\"UP\"");
    }

    /** Anybody gets the files of the console, with a policy for the browser. The settings need a key. */
    @Test
    void servesTheConsole() throws Exception {
        HttpResponse<String> page = call("GET", "/", null, null);

        assertThat(page.statusCode()).isEqualTo(200);
        assertThat(page.body()).isEqualTo("the console");
        assertThat(page.headers().firstValue("Content-Security-Policy")).get().asString()
                .contains("default-src 'none'").contains("frame-ancestors 'none'");
        assertThat(call("GET", "/api/v1/settings", null, null).statusCode()).isEqualTo(401);
        assertThat(call("GET", "/api/v1/settings", "read", null).body())
                .isEqualTo("{\"forgeUrl\":\"http://localhost:3002/maintainer\"}");
    }

    /** Each role may do its part and nothing else. */
    @Test
    void rolesLimitWhatAKeyMayDo() throws Exception {
        String start = "{\"target\":\"app-without-a-plan\"}";

        assertThat(call("GET", "/api/v1/runs", null, null).statusCode()).isEqualTo(401);
        assertThat(call("GET", "/api/v1/runs", "wrong", null).statusCode()).isEqualTo(401);
        assertThat(call("GET", "/api/v1/runs", "read", null).statusCode()).isEqualTo(200);
        assertThat(call("GET", "/api/v1/runs", "operate", null).statusCode()).isEqualTo(200);
        assertThat(call("POST", "/api/v1/runs", null, start).statusCode()).isEqualTo(401);
        assertThat(call("POST", "/api/v1/runs", "read", start).statusCode()).isEqualTo(403);
        assertThat(call("POST", "/api/v1/runs", "operate", start).statusCode()).isEqualTo(404);
        assertThat(call("GET", "/actuator/env", "operate", null).statusCode()).isEqualTo(403);
        assertThat(call("DELETE", "/api/v1/runs", "operate", null).statusCode()).isEqualTo(403);
    }

    /** Wrong input is an answer and not an error of the server. */
    @Test
    void wrongInputIsRefused() throws Exception {
        assertThat(call("POST", "/api/v1/runs", "operate", "{\"target\":\"../app\"}").statusCode()).isEqualTo(400);
        assertThat(call("POST", "/api/v1/runs", "operate", "{}").statusCode()).isEqualTo(400);
        assertThat(call("POST", "/api/v1/runs", "operate", "x").statusCode()).isEqualTo(400);
        assertThat(call("GET", "/api/v1/runs/x", "read", null).statusCode()).isEqualTo(400);
        assertThat(call("GET", "/api/v1/runs/" + UUID.randomUUID(), "read", null).statusCode()).isEqualTo(404);
    }

    /** A run from the request to the end: workflow, gate, database, audit log and events. */
    @Test
    void runsAPlanToItsEnd() throws Exception {
        HttpResponse<String> started = call("POST", "/api/v1/runs", "operate", "{\"target\":\"app\"}");
        assertThat(started.statusCode()).isEqualTo(202);
        String run = json.readTree(started.body()).path("id").asString();

        answer(run + "_log4j-2_1", GOOD);
        answer(run + "_log4j-2_pr", "pull_request.number 12\n");
        String broken = GOOD.replace("build.exit_status 0", "build.exit_status 1");
        answer(run + "_java-time_1", broken);
        answer(run + "_java-time_2", broken);

        JsonNode details = await(() -> read("/api/v1/runs/" + run),
                node -> "FINISHED".equals(node.path("run").path("status").asString()));
        assertThat(details.path("run").path("startedBy").asString()).isEqualTo("ops");
        assertThat(details.path("steps").valueStream().map(step -> step.path("status").asString()))
                .containsExactly("READY", "ESCALATED", "BLOCKED");
        assertThat(details.path("steps").path(0).path("pullRequest").asInt()).isEqualTo(12);
        assertThat(details.path("steps").path(1).path("pullRequest").isNull()).isTrue();
        JsonNode decisions = details.path("steps").path(1).path("decisions");
        assertThat(decisions.valueStream().map(it -> it.path("outcome").asString()))
                .containsExactly("RETRY", "ESCALATE");
        JsonNode decision = decisions.path(1);
        assertThat(decision.path("facts").path("build.exit_status").asInt()).isEqualTo(1);
        assertThat(decision.path("findings").path(0).path("rule").asString()).isEqualTo("builds");

        List<JsonNode> audit = read("/api/v1/runs/" + run + "/audit").valueStream().toList();
        assertThat(audit).extracting(entry -> entry.path("type").asString()).containsExactly("RUN_STARTED",
                "GATE_DECISION", "PULL_REQUEST_OPENED", "GATE_DECISION", "GATE_DECISION", "STEP_BLOCKED", "RUN_FINISHED");
        assertThat(audit.getFirst().path("actor").asString()).isEqualTo("ops");
        assertThat(read("/api/v1/runs/" + run + "/audit?after=" + audit.get(audit.size() - 2).path("seq").asLong()).size()).isOne();

        List<JsonNode> events = events(run, audit.size());
        assertThat(events).extracting(event -> event.path("type").asString())
                .isEqualTo(audit.stream().map(entry -> entry.path("type").asString()).toList());
        assertThat(events).extracting(event -> event.path("audit_hash").asString())
                .isEqualTo(audit.stream().map(entry -> entry.path("hash").asString()).toList());
    }

    /** The table refuses every change of what is written. */
    @Test
    void theAuditTableIsAppendOnly() {
        for (String change : List.of("UPDATE audit_log SET actor = 'x'", "DELETE FROM audit_log",
                "TRUNCATE audit_log")) {
            assertThatThrownBy(() -> jdbc.sql(change).update()).hasStackTraceContaining("append-only");
        }
    }

    /** Waits for a request of the application and answers it, as the script does. */
    private static void answer(String name, String facts) throws Exception {
        Path request = directory.resolve("jobs/in").resolve(name + ".req");
        await(() -> request, Files::exists);
        Path draft = Files.writeString(directory.resolve("jobs/out").resolve(name + ".tmp"), facts);
        Files.move(draft, directory.resolve("jobs/out").resolve(name + ".facts"));
    }

    /** Asks again and again until the answer is the right one. */
    private static <T> T await(Supplier<T> question, Predicate<T> right) throws Exception {
        Instant end = Instant.now().plus(PATIENCE);
        T last = question.get();
        while (!right.test(last)) {
            assertThat(Instant.now()).as("waited too long, last answer: %s", last).isBefore(end);
            Thread.sleep(100);
            last = question.get();
        }
        return last;
    }

    /** Reads the events of a run from Kafka. */
    private List<JsonNode> events(String run, int count) {
        Properties settings = new Properties();
        settings.putAll(Map.of("bootstrap.servers", environment.getRequiredProperty("spring.kafka.bootstrap-servers"),
                "group.id", "test-" + run, "auto.offset.reset", "earliest"));
        List<JsonNode> events = new ArrayList<>();
        try (var consumer = new KafkaConsumer<>(settings, new StringDeserializer(), new StringDeserializer())) {
            consumer.subscribe(List.of("migra.runs"));
            Instant end = Instant.now().plus(PATIENCE);
            while (events.size() < count && Instant.now().isBefore(end)) {
                consumer.poll(Duration.ofMillis(500)).forEach(message -> {
                    if (run.equals(message.key())) {
                        events.add(json.readTree(message.value()));
                    }
                });
            }
        }
        return events;
    }

    /** Reads JSON with the key of a viewer. */
    private JsonNode read(String path) {
        try {
            HttpResponse<String> response = call("GET", path, "read", null);
            assertThat(response.statusCode()).isEqualTo(200);
            return json.readTree(response.body());
        } catch (IOException | InterruptedException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Calls the running application. The key and the body can be missing. */
    private HttpResponse<String> call(String method, String path, String key, String body)
            throws IOException, InterruptedException {
        String port = environment.getRequiredProperty("local.server.port");
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .method(method, body == null ? HttpRequest.BodyPublishers.noBody()
                        : HttpRequest.BodyPublishers.ofString(body));
        if (key != null) {
            request.header("X-Api-Key", key);
        }
        if (body != null) {
            request.header("Content-Type", "application/json");
        }
        return http.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }
}
