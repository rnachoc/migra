package io.github.rnachoc.migra.shadow;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.sun.net.httpserver.HttpExchange;
import io.github.rnachoc.migra.verifier.compare.AnswerComparator;
import io.github.rnachoc.migra.verifier.compare.Rules;
import io.github.rnachoc.migra.verifier.endpoint.Endpoint;
import io.github.rnachoc.migra.verifier.traffic.Exchange;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/**
 * Tests the proxy with two small applications, over HTTP.
 *
 * @author Ignacio Rodriguez Caro
 */
class ShadowTest {

    private static final int MAX_BODY = 1000;

    private final HttpClient client = HttpClient.newHttpClient();
    private final List<Divergence> published = new CopyOnWriteArrayList<>();
    private final List<Exchange> kept = new CopyOnWriteArrayList<>();
    private final List<String> atCandidate = new CopyOnWriteArrayList<>();
    private final List<AutoCloseable> open = new CopyOnWriteArrayList<>();
    private Mirror mirror;
    private int port;

    /** An application of a test. */
    private interface Application {

        /** Returns the body of the answer, and may set another status than 200. */
        String answer(HttpExchange exchange, String body, int[] status) throws IOException;
    }

    /** Stops everything that a test started. */
    @AfterEach
    void close() throws Exception {
        for (AutoCloseable it : open.reversed()) {
            it.close();
        }
        client.close();
    }

    /** Starts an application and returns its address. */
    private String start(Application application) {
        ShadowServer server = new ShadowServer(0, "/", exchange -> {
            try (exchange) {
                int[] status = {200};
                String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
                byte[] answer = application.answer(exchange, body, status).getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().set("Content-Type", "text/plain");
                exchange.sendResponseHeaders(status[0], answer.length == 0 ? -1 : answer.length);
                exchange.getResponseBody().write(answer);
            }
        });
        open.add(server);
        return "http://localhost:" + server.port();
    }

    /** Starts the proxy in front of two versions. */
    private void shadow(String legacy, String candidate, long maxQueue) {
        Upstream one = new Upstream(legacy, Duration.ofSeconds(10));
        Upstream other = new Upstream(candidate, Duration.ofSeconds(10));
        Operations operations = new Operations(List.of(new Endpoint("GET", "/orders/{id}", List.of(), "", false),
                new Endpoint("GET", "/orders/last", List.of(), "", false),
                new Endpoint("POST", "/orders", List.of(), "", true)));
        mirror = new Mirror(other, new AnswerComparator(new Rules(Set.of("content-type"), List.of())), operations,
                new DivergencePublisher() {
                    @Override
                    public void publish(Divergence divergence) {
                        published.add(divergence);
                    }

                    @Override
                    public long failures() {
                        return 0;
                    }

                    @Override
                    public void close() {
                        // There is nothing to close.
                    }
                }, kept::add, maxQueue);
        ShadowServer proxy = new ShadowServer(0, "/", new ProxyHandler(one, mirror, MAX_BODY));
        port = proxy.port();
        open.addAll(List.of(one, other, mirror, proxy));
    }

    /** Sends a request through the proxy. */
    private HttpResponse<String> send(String method, String path, String body) throws Exception {
        return client.send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .method(method, body == null ? BodyPublishers.noBody() : BodyPublishers.ofString(body))
                .header("Authorization", "Basic " + Base64.getEncoder().encodeToString("ana:word".getBytes()))
                .timeout(Duration.ofSeconds(10)).build(), BodyHandlers.ofString());
    }

    /** Waits until the new version has nothing left, and returns the numbers. */
    private Traffic settled() throws InterruptedException {
        for (int i = 0; i < 500 && mirror.traffic().pending() > 0; i++) {
            Thread.sleep(10);
        }
        assertEquals(0, mirror.traffic().pending());
        return mirror.traffic();
    }

    /** Both versions get the same request, and the client gets the answer of the old one. */
    @Test
    void comparesTheSameRequest() throws Exception {
        Application echo = (exchange, body, status) -> {
            status[0] = 201;
            exchange.getResponseHeaders().set("X-Seen", exchange.getRequestHeaders().getFirst("Authorization"));
            return exchange.getRequestMethod() + " " + exchange.getRequestURI() + " " + body;
        };
        shadow(start(echo), start((exchange, body, status) -> {
            atCandidate.add(echo.answer(exchange, body, status));
            return atCandidate.getLast();
        }), 100_000);

        HttpResponse<String> response = send("POST", "/orders?x=%C3%B1", "ñ");

        assertEquals(201, response.statusCode());
        assertEquals("POST /orders?x=%C3%B1 ñ", response.body());
        assertTrue(response.headers().firstValue("X-Seen").orElseThrow().startsWith("Basic "));
        Traffic traffic = settled();
        assertEquals(List.of("POST /orders?x=%C3%B1 ñ"), atCandidate);
        assertEquals(1, traffic.compared());
        assertEquals(0, traffic.different());
        assertEquals(Map.of("POST /orders", 1L), traffic.usedOperations());
        assertEquals(List.of("GET /orders/last", "GET /orders/{id}"), traffic.unusedOperations());
        assertEquals(33, traffic.usedPercent());
    }

    /** What goes to other systems has no data of the client. What stays here can be replayed. */
    @Test
    void reportsADivergence() throws Exception {
        shadow(start((_, _, _) -> "old"), start((_, _, status) -> {
            status[0] = 400;
            return "new";
        }), 100_000);

        assertEquals("old", send("GET", "/orders/77?name=Ana", null).body());
        assertEquals("old", send("GET", "/orders/last/", null).body());

        assertEquals(2, settled().different());
        assertEquals(new Divergence("1", "GET /orders/{id}", false, false, 200, 400,
                List.of("status", "body line 1")),
                published.getFirst());
        assertEquals("GET /orders/last", published.getLast().operation());
        assertFalse(published.getLast().afterWrite());
        assertEquals("/orders/77?name=Ana", kept.getFirst().request().path());
        assertEquals("ana", kept.getFirst().request().user());
        assertNull(kept.getFirst().request().body());
        assertEquals("old", kept.getFirst().answer().body().text());
        assertFalse(kept.toString().contains("word"), "the password was kept");
    }

    /** After a write that went well in only one version, the data are different, and so are later answers. */
    @Test
    void saysWhatMayBeAConsequence() throws Exception {
        shadow(start((_, _, _) -> "old"), start((_, _, status) -> {
            status[0] = 400;
            return "new";
        }), 100_000);

        send("POST", "/orders", "a");
        send("GET", "/orders/1", null);

        settled();
        assertEquals(List.of(false, true), published.stream().map(Divergence::afterWrite).toList());
    }

    /** A new version that hangs or does not run does not slow down the client. */
    @Test
    void doesNotWaitForTheNewVersion() throws Exception {
        CountDownLatch end = new CountDownLatch(1);
        shadow(start((_, _, _) -> "old"), start((_, _, _) -> {
            try {
                end.await(20, TimeUnit.SECONDS);
            } catch (InterruptedException _) {
                Thread.currentThread().interrupt();
            }
            return "old";
        }), 100_000);

        assertEquals("old", send("GET", "/orders/1", null).body());
        assertEquals("old", send("GET", "/orders/2", null).body());

        assertEquals(2, mirror.traffic().pending());
        end.countDown();
        assertEquals(0, settled().different());
    }

    /** A new version that is down is a divergence, not an error for the client. */
    @Test
    void survivesANewVersionThatIsDown() throws Exception {
        shadow(start((_, _, _) -> "old"), "http://localhost:1", 100_000);

        assertEquals("old", send("GET", "/orders/1", null).body());

        assertEquals(1, settled().different());
        assertEquals(0, published.getFirst().actual());
    }

    /** A big body reaches the old version and the client, and the new version misses it. */
    @Test
    void passesBigBodies() throws Exception {
        shadow(start((_, body, _) -> body), start((_, body, _) -> body), 100_000);
        String big = "x".repeat(50 * MAX_BODY);

        assertEquals("old", send("GET", "/orders/1", "old").body());
        assertEquals(big, send("GET", "/orders/1", big).body());
        assertFalse(settled().outOfSync());
        assertEquals(big, send("POST", "/orders", big).body());

        Traffic traffic = settled();
        assertEquals(3, traffic.requests());
        assertEquals(1, traffic.compared());
        assertEquals(2, traffic.notMirrored());
        assertTrue(traffic.outOfSync());
    }

    /** Without space in the queue, requests are missed and counted. After a missed write, nothing is compared. */
    @Test
    void missesRequestsWithoutSpace() throws Exception {
        shadow(start((_, _, _) -> "old"), start((_, _, _) -> "new"), 10);

        assertEquals("old", send("GET", "/orders/1", null).body());
        assertFalse(mirror.traffic().outOfSync());
        assertEquals("old", send("POST", "/orders", "a").body());

        assertTrue(mirror.traffic().outOfSync());
        assertEquals(2, mirror.traffic().notMirrored());
        assertEquals(0, mirror.traffic().compared());
    }

    /** An old version that does not answer is an error for the client, as without the proxy. */
    @Test
    void tellsTheClientWhenTheOldVersionIsDown() throws Exception {
        shadow("http://localhost:1", start((_, _, _) -> "new"), 100_000);

        assertEquals(502, send("GET", "/orders/1", null).statusCode());
        assertEquals(1, mirror.traffic().notMirrored());
    }

    /** HEAD keeps the length of what GET would answer, and an answer without a body stays without one. */
    @Test
    void keepsAnswersWithoutABody() throws Exception {
        Application empty = (_, _, status) -> {
            status[0] = 204;
            return "";
        };
        shadow(start(empty), start(empty), 100_000);

        assertEquals(204, send("DELETE", "/orders/1", null).statusCode());
        assertEquals(204, send("HEAD", "/orders/1", null).statusCode());

        assertEquals(0, settled().different());
    }
}
