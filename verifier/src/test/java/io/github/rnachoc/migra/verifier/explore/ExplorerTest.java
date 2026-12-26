package io.github.rnachoc.migra.verifier.explore;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.rnachoc.migra.verifier.endpoint.Endpoint;
import io.github.rnachoc.migra.verifier.endpoint.Endpoint.Parameter;
import io.github.rnachoc.migra.verifier.traffic.Answer;
import io.github.rnachoc.migra.verifier.traffic.Body;
import io.github.rnachoc.migra.verifier.traffic.Exchange;
import io.github.rnachoc.migra.verifier.traffic.Request;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.junit.jupiter.api.Test;

/**
 * Tests the scenario that the explorer makes for a small application in memory.
 *
 * @author Ignacio Rodriguez Caro
 */
class ExplorerTest {

    private static final Parameter ID = new Parameter("id", true, "java.lang.Long", true);
    private static final List<Endpoint> ENDPOINTS = List.of(
            new Endpoint("GET", "/orders", List.of(), "", false),
            new Endpoint("POST", "/orders", List.of(), "", true),
            new Endpoint("GET", "/orders/search", List.of(new Parameter("name", false, "java.lang.String", true),
                    new Parameter("page", false, "int", false)), "", false),
            new Endpoint("GET", "/orders/{id}", List.of(ID), "", false),
            new Endpoint("PUT", "/orders/{id}", List.of(ID), "", true),
            new Endpoint("DELETE", "/orders/{id}", List.of(ID), "", false),
            new Endpoint("POST", "/jobs", List.of(), "", false),
            new Endpoint("GET", "/report", List.of(new Parameter("dateFrom", false, "java.lang.String", true),
                    new Parameter("rate", false, "java.math.BigDecimal", true),
                    new Parameter("all", false, "boolean", true)), "", false));

    private final Map<String, String> orders = new TreeMap<>(Map.of(
            "7", "{\"id\":7,\"name\":\"Ana 1\"}", "8", "{\"id\":8,\"name\":\"Eva 2\"}"));

    /** Makes an answer. */
    private static Answer answer(int status, String body) {
        return new Answer(status, new TreeMap<>(), Body.of(body.getBytes(StandardCharsets.UTF_8)), null);
    }

    /** Answers like an application with orders in memory. New orders start at 9. */
    private Answer application(Request request) {
        if (request.user() == null) {
            return answer(401, "");
        }
        String path = request.path().replaceFirst("\\?.*", "");
        String id = path.replaceFirst("^/orders/", "");
        return switch (request.method() + (path.equals("/orders") ? " list" : orders.containsKey(id) ? " item" : "")) {
            case "GET list" -> answer(200, orders.values().toString());
            case "GET item" -> answer(200, orders.get(id));
            case "POST list" -> {
                String text = request.body().text();
                if (!text.contains("name")) {
                    yield answer(400, "");
                }
                String next = String.valueOf(orders.size() + 7);
                orders.put(next, text.replaceFirst("\\{", "{\"id\":" + next + ","));
                yield answer(201, orders.get(next));
            }
            case "PUT item" -> {
                orders.put(id, request.body().text());
                yield answer(200, orders.get(id));
            }
            case "DELETE item" -> {
                orders.remove(id);
                yield answer(204, "");
            }
            default -> path.equals("/orders/search") || path.equals("/report") || path.equals("/jobs")
                    ? answer(200, "{}") : answer(404, "");
        };
    }

    /** Explores the application and returns each request as a text. */
    private List<String> explore(List<String> users, Request... handWritten) {
        List<String> sent = new ArrayList<>();
        for (Exchange exchange : new Explorer(this::application, ENDPOINTS, users).explore(List.of(handWritten))) {
            Request request = exchange.request();
            sent.add(String.join(" ", request.method(), request.path(), String.valueOf(request.user()),
                    request.body() == null ? "" : request.body().text()).strip());
        }
        return sent;
    }

    /** Uses the values of the first list to read one item, the last one and one that does not exist. */
    @Test
    void readsWithValuesOfEarlierAnswers() {
        List<String> sent = explore(List.of("boss"));

        assertEquals("GET /orders boss", sent.getFirst());
        assertTrue(sent.containsAll(List.of("GET /orders/search?name=Ana%201 boss",
                "GET /orders/search?name=Ana%201&page=1 boss", "GET /orders/search?name=Eva%202 boss",
                "GET /orders/search?name=no-such-value boss", "GET /orders/7 boss", "GET /orders/8 boss",
                "GET /orders/999999999 boss")), sent.toString());
    }

    /** Gives a value of the right type when no answer has one. */
    @Test
    void makesUpAValueByType() {
        assertTrue(explore(List.of("boss")).contains("GET /report?dateFrom=2024-09-15&rate=1234.5&all=true boss"));
    }

    /** Tries each operation that works with a slash, an extension, another method and other users. */
    @Test
    void probesTheOperationsThatWork() {
        List<String> sent = explore(List.of("boss", "clerk"));

        assertTrue(sent.containsAll(List.of("GET /orders/ boss", "GET /orders.json boss", "GET /orders/7/ boss",
                "GET /orders/search/?name=Ana%201 boss", "GET /orders/search.json?name=Ana%201 boss",
                "HEAD /orders/7 boss", "GET /orders/7 clerk", "GET /orders/7 null")), sent.toString());
    }

    /** Creates, changes, reads and deletes the same item, after all the reads. */
    @Test
    void goesThroughTheLifeOfAnItem() {
        List<String> sent = explore(List.of("boss"));
        List<String> life = sent.subList(sent.indexOf("POST /orders boss {\"name\":\"Eva 2\"}"), sent.size());

        assertEquals(List.of("POST /orders boss {\"name\":\"Eva 2\"}", "POST /orders boss {\"name\":\"Eva 9\"}",
                "PUT /orders/10 boss {\"name\":\"Eva 8\"}", "GET /orders/10 boss", "DELETE /orders/10 boss",
                "GET /orders/10 boss", "POST /orders boss {\"name\":\"Eva 7\"}"), life.subList(0, 7));
        assertTrue(life.contains("GET /orders boss"));
    }

    /** Sends content that is not valid and changes without a permission. */
    @Test
    void sendsChangesToRefuse() {
        List<String> sent = explore(List.of("boss", "clerk"));

        assertTrue(sent.containsAll(List.of("POST /orders boss {}", "POST /orders boss {\"", "POST /orders boss text",
                "PUT /orders/999999999 boss {}", "DELETE /orders/999999999 boss", "POST /orders clerk {}",
                "DELETE /orders/999999999 null", "POST /jobs boss", "POST /jobs clerk")), sent.toString());
    }

    /** Sends the requests of a person before the first change of its own. */
    @Test
    void sendsTheRequestsOfAPersonBeforeTheChanges() {
        List<String> sent = explore(List.of("boss"),
                new Request(null, "GET", "/special", "boss", null, null, null, "special case"));

        assertTrue(sent.indexOf("GET /special boss") > 0);
        assertFalse(sent.subList(0, sent.indexOf("GET /special boss")).stream().anyMatch(it -> it.startsWith("POST")));
    }

    /** Works without users, and then nothing is sent twice for others. */
    @Test
    void worksWithoutUsers() {
        List<Exchange> exchanges = new Explorer(_ -> answer(200, "[]"), ENDPOINTS, List.of()).explore(List.of());

        assertTrue(exchanges.stream().allMatch(exchange -> exchange.request().user() == null));
        assertTrue(exchanges.stream().noneMatch(exchange -> exchange.request().why().contains("another user")));
    }

    /** Takes the id of a new item from the header when the answer has no content. */
    @Test
    void findsTheIdInTheHeader() {
        List<String> sent = new ArrayList<>();
        new Explorer(request -> {
            sent.add(request.method() + " " + request.path());
            return "POST".equals(request.method())
                    ? new Answer(201, new TreeMap<>(Map.of("location", List.of("http://host/orders/55"))),
                            Body.of(new byte[0]), null)
                    : answer(200, orders.values().toString());
        }, ENDPOINTS, List.of()).explore(List.of());

        assertTrue(sent.contains("DELETE /orders/55"), sent.toString());
    }

    /** Numbers the requests in the order in which it sent them. */
    @Test
    void numbersTheRequests() {
        List<Exchange> exchanges = new Explorer(this::application, ENDPOINTS, List.of("boss")).explore(List.of());

        assertEquals("0001", exchanges.getFirst().request().id());
        assertEquals(String.format("%04d", exchanges.size()), exchanges.getLast().request().id());
    }
}
