package io.github.rnachoc.migra.verifier.explore;

import io.github.rnachoc.migra.verifier.endpoint.Endpoint;
import io.github.rnachoc.migra.verifier.traffic.Answer;
import io.github.rnachoc.migra.verifier.traffic.Body;
import io.github.rnachoc.migra.verifier.traffic.Exchange;
import io.github.rnachoc.migra.verifier.traffic.Request;
import io.github.rnachoc.migra.verifier.traffic.Sender;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * Makes a scenario by using the application: it reads what every operation returns, takes real values from the answers
 * for the next requests, and then creates, changes and deletes. The same application with the same data always gives the
 * same scenario. Reads go first, so that they see the initial data.
 *
 * @author Ignacio Rodriguez Caro
 */
public final class Explorer {

    private static final String JSON_TYPE = "application/json";
    private static final String UNKNOWN_NUMBER = "999999999";
    private static final String UNKNOWN_TEXT = "no-such-value";
    private static final List<String> NUMBERS = List.of("int", "long", "short", "java.lang.Integer", "java.lang.Long",
            "java.lang.Short", "java.math.BigInteger");
    private static final List<String> DECIMALS = List.of("double", "float", "java.lang.Double", "java.lang.Float",
            "java.math.BigDecimal");
    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final Sender sender;
    private final List<Endpoint> endpoints;
    private final List<String> users;
    private final KnownValues known = new KnownValues();
    private final List<Exchange> exchanges = new ArrayList<>();
    private final Map<Endpoint, String> working = new HashMap<>();

    /** Creates an explorer. The first user sends every request that does not check the access of the others. */
    public Explorer(Sender sender, List<Endpoint> endpoints, List<String> users) {
        this.sender = sender;
        this.endpoints = endpoints;
        this.users = users;
    }

    /** Uses the application and returns what was sent and answered. The requests of a person go before the changes. */
    public List<Exchange> explore(List<Request> handWritten) {
        List<Endpoint> reads = endpoints.stream().filter(endpoint -> "GET".equals(endpoint.method())).toList();
        List<Endpoint> lists = reads.stream().filter(endpoint -> !endpoint.hasVariables()).toList();
        lists.forEach(endpoint -> readWithValues(endpoint, "reads the initial data"));
        reads.stream().filter(Endpoint::hasVariables).forEach(endpoint -> readWithValues(endpoint, "reads one item"));
        reads.forEach(this::probe);
        handWritten.forEach(this::send);
        for (Endpoint endpoint : endpoints) {
            if ("POST".equals(endpoint.method())) {
                create(endpoint);
            }
        }
        endpoints.stream().filter(endpoint -> !"GET".equals(endpoint.method())).forEach(this::refusedChanges);
        lists.forEach(endpoint -> send("GET", pathWith(endpoint, 0, false), first(), "reads the data after the changes"));
        return List.copyOf(exchanges);
    }

    /** Reads an operation with the first known value, the last one and one that does not exist. */
    private void readWithValues(Endpoint endpoint, String why) {
        String path = pathWith(endpoint, 0, false);
        Answer answer = send("GET", path, first(), why);
        if (answer.succeeded()) {
            known.learn(endpoint.path(), answer.body().bytes());
            working.put(endpoint, path);
        }
        List<String> others = new ArrayList<>(List.of(pathWith(endpoint, -1, false), pathWith(endpoint, 0, true)));
        if (endpoint.parameters().stream().anyMatch(Endpoint.Parameter::required) || endpoint.hasVariables()) {
            others.add(unknown(endpoint));
        }
        others.stream().distinct().filter(other -> !other.equals(path))
                .forEach(other -> {
                    if (send("GET", other, first(), why + ", with other values").succeeded()) {
                        working.putIfAbsent(endpoint, other);
                    }
                });
    }

    /** Checks how strict the application is with the path, the type and the user of a request that works. */
    private void probe(Endpoint endpoint) {
        String full = working.get(endpoint);
        if (full == null) {
            return;
        }
        String path = withoutQuery(full);
        String query = full.substring(path.length());
        if (!path.endsWith("/")) {
            send("GET", path + "/" + query, first(), "same path with a slash at the end");
            send("GET", path + ".json" + query, first(), "same path with an extension");
        }
        send(new Request(null, "GET", full, first(), "application/xml", null, null, "asks for another type"));
        send("HEAD", full, first(), "asks only for the headers");
        otherUsers().forEach(user -> send("GET", full, user, "same request by another user or by nobody"));
    }

    /** Creates an item, changes it, reads it and deletes it. */
    private void create(Endpoint endpoint) {
        List<ObjectNode> items = known.itemsFor(endpoint.path());
        if (!endpoint.readsBody() || items.isEmpty()) {
            send("POST", pathWith(endpoint, 0, false), first(), "runs an operation without a body");
            return;
        }
        String path = pathWith(endpoint, 0, false);
        sendJson("POST", path, first(), NewItems.copy(items.getLast()), "creates an item like one that exists");
        Answer created = sendJson("POST", path, first(), NewItems.fresh(items, 0), "creates an item");
        String id = created.succeeded() ? idOf(created) : null;
        if (id == null) {
            return;
        }
        List<Endpoint> onItem = endpoints.stream()
                .filter(item -> item.path().matches("\\Q" + endpoint.path() + "\\E/\\{[^/]+}")).toList();
        for (Endpoint item : onItem) {
            if ("PUT".equals(item.method()) || "PATCH".equals(item.method())) {
                sendJson(item.method(), item.fill(_ -> encode(id)), first(), NewItems.fresh(items, 1),
                        "changes the new item");
                send("GET", item.fill(_ -> encode(id)), first(), "reads the changed item");
            }
        }
        for (Endpoint item : onItem) {
            if ("DELETE".equals(item.method())) {
                send("DELETE", item.fill(_ -> encode(id)), first(), "deletes the new item");
                send("GET", item.fill(_ -> encode(id)), first(), "reads the deleted item");
            }
        }
        // One more stays, so that the lists after the changes are not the ones from before.
        sendJson("POST", path, first(), NewItems.fresh(items, 2), "creates an item that stays");
    }

    /** Sends changes that the application should refuse: no content, broken content, no such item, no permission. */
    private void refusedChanges(Endpoint endpoint) {
        String path = endpoint.hasVariables() ? unknown(endpoint) : pathWith(endpoint, 0, false);
        if (endpoint.readsBody()) {
            for (String body : List.of("{}", "{\"")) {
                send(json(endpoint.method(), path, first(), body, "sends content that is not valid"));
            }
            send(new Request(null, endpoint.method(), path, first(), null, "text/plain",
                    Body.of("text".getBytes(StandardCharsets.UTF_8)), "sends another type of content"));
        } else if (endpoint.hasVariables()) {
            send(endpoint.method(), path, first(), "changes something that does not exist");
        }
        for (String user : otherUsers()) {
            send(endpoint.readsBody() ? json(endpoint.method(), path, user, "{}", "change by another user or by nobody")
                    : new Request(null, endpoint.method(), path, user, null, null, null,
                            "change by another user or by nobody"));
        }
    }

    /** Returns the path of an operation with known values. A negative index counts from the last one. */
    private String pathWith(Endpoint endpoint, int index, boolean optional) {
        return path(endpoint, optional, parameter -> {
            List<String> values = known.valuesOf(endpoint.path(), parameter.name());
            return values.isEmpty() ? example(parameter) : values.get(Math.floorMod(index, values.size()));
        });
    }

    /** Returns the path of an operation with values that do not exist. */
    private String unknown(Endpoint endpoint) {
        return path(endpoint, false, parameter ->
                NUMBERS.contains(parameter.type()) || DECIMALS.contains(parameter.type()) ? UNKNOWN_NUMBER : UNKNOWN_TEXT);
    }

    /** Fills the path and the query of an operation. */
    private static String path(Endpoint endpoint, boolean optional,
                               Function<Endpoint.Parameter, String> valueOf) {
        Map<String, Endpoint.Parameter> inPath = new LinkedHashMap<>();
        endpoint.parameters().stream().filter(Endpoint.Parameter::inPath)
                .forEach(parameter -> inPath.put(parameter.name(), parameter));
        String path = endpoint.fill(name -> encode(valueOf.apply(inPath.getOrDefault(name,
                new Endpoint.Parameter(name, true, "java.lang.String", true)))));
        String query = endpoint.parameters().stream()
                .filter(parameter -> !parameter.inPath() && (parameter.required() || optional))
                .map(parameter -> encode(parameter.name()) + "=" + encode(valueOf.apply(parameter)))
                .collect(Collectors.joining("&"));
        return query.isEmpty() ? path : path + "?" + query;
    }

    /** Returns a value for a parameter that no answer has shown. */
    private static String example(Endpoint.Parameter parameter) {
        if (NUMBERS.contains(parameter.type())) {
            return "1";
        }
        if (DECIMALS.contains(parameter.type())) {
            return "1234.5";
        }
        if (parameter.type().endsWith("oolean")) {
            return "true";
        }
        return parameter.name().toLowerCase(Locale.ROOT).contains("date") ? "2024-09-15" : "a";
    }

    /** Returns the id of a new item, from its content or from the header that points to it. */
    private static String idOf(Answer created) {
        try {
            String id = JSON.readTree(created.body().bytes()).path("id").asString("");
            if (!id.isEmpty()) {
                return id;
            }
        } catch (JacksonException _) {
            // The answer has no JSON. The header can still have the id.
        }
        return created.headers().getOrDefault("location", List.of()).stream()
                .map(location -> location.substring(location.lastIndexOf('/') + 1))
                .filter(last -> !last.isEmpty()).findFirst().orElse(null);
    }

    /** Sends a request without content. */
    private Answer send(String method, String path, String user, String why) {
        return send(new Request(null, method, path, user, null, null, null, why));
    }

    /** Sends an object as JSON. */
    private Answer sendJson(String method, String path, String user, ObjectNode content, String why) {
        return send(json(method, path, user, content.toString(), why));
    }

    /** Makes a request with JSON, or with a text that says to be JSON. */
    private static Request json(String method, String path, String user, String content, String why) {
        return new Request(null, method, path, user, null, JSON_TYPE,
                Body.of(content.getBytes(StandardCharsets.UTF_8)), why);
    }

    /** Sends a request and adds it to the scenario. */
    private Answer send(Request request) {
        Request numbered = request.withId(String.format("%04d", exchanges.size() + 1));
        Answer answer = sender.send(numbered);
        exchanges.add(new Exchange(numbered, answer, null));
        return answer;
    }

    /** Returns the user that sends the normal requests, or {@code null} without users. */
    private String first() {
        return users.isEmpty() ? null : users.getFirst();
    }

    /** Returns the other users and nobody. Without users there is only one way to send a request. */
    private List<String> otherUsers() {
        List<String> others = new ArrayList<>();
        if (!users.isEmpty()) {
            others.addAll(users.subList(1, users.size()));
            others.add(null);
        }
        return others;
    }

    /** Returns a path without its query. */
    private static String withoutQuery(String path) {
        int mark = path.indexOf('?');
        return mark < 0 ? path : path.substring(0, mark);
    }

    /** Encodes a value for a path or a query. */
    private static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8).replace("+", "%20");
    }
}
