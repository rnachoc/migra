package io.github.rnachoc.migra.verifier.compare;

import static org.junit.jupiter.api.Assertions.assertEquals;

import io.github.rnachoc.migra.verifier.traffic.Answer;
import io.github.rnachoc.migra.verifier.traffic.Body;
import io.github.rnachoc.migra.verifier.traffic.Request;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * Tests what counts as the same answer.
 *
 * @author Ignacio Rodriguez Caro
 */
class AnswerComparatorTest {

    private static final Request REQUEST = new Request("1", "GET", "/orders?all=true", null, null, null, null, "test");
    private static final String JSON = "application/json";

    @TempDir
    private Path directory;

    /** Makes an answer with a type and a text. */
    private static Answer answer(int status, String type, String body) {
        return new Answer(status, new TreeMap<>(Map.of("content-type", List.of(type))),
                Body.of(body.getBytes(StandardCharsets.UTF_8)), null);
    }

    /** Creates a comparator with the rules of a YAML text. */
    private AnswerComparator with(String rules) throws IOException {
        return new AnswerComparator(Rules.read(Files.writeString(directory.resolve("rules.yaml"), "rules:\n" + rules)));
    }

    /** Compares two JSON bodies with some rules. */
    private List<Difference> json(String rules, String expected, String actual) throws IOException {
        return with(rules).compare(REQUEST, answer(200, JSON, expected), answer(200, JSON, actual));
    }

    /** Takes two ways to write the same JSON as equal. */
    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "{\"a\":1,\"b\":2} | {\"b\":2,\"a\":1}",
            "{\"a\":12.50} | {\"a\":12.5}",
            "{\"a\":1} | {\"a\":1.0}",
            "[1, 2] | [1,2]",
            "12345678901234567890.10 | 12345678901234567890.1"})
    void takesTheSameJsonAsEqual(String expected, String actual) throws IOException {
        assertEquals(List.of(), json("  []", expected, actual));
    }

    /** Finds the place of each difference in JSON. */
    @ParameterizedTest
    @CsvSource(delimiter = '|', nullValues = "none", value = {
            "{\"a\":1} | {\"a\":2} | body /a | 1 | 2",
            "{\"a\":1} | {\"a\":\"1\"} | body /a | 1 | \"1\"",
            "{\"a\":null} | {} | body /a | null | none",
            "{} | {\"a\":[]} | body /a | none | []",
            "[1,2] | [1] | body /1 | 2 | none",
            "[{\"a\":1}] | [{\"a\":true}] | body /0/a | 1 | true",
            "1 | {} | body / | 1 | {}",
            "12345678901234567890.12 | 12345678901234567890.13 | body / | 12345678901234567890.12 | 12345678901234567890.13"})
    void findsDifferencesInJson(String expected, String actual, String where, String before, String after)
            throws IOException {
        assertEquals(List.of(new Difference(where, before, after)), json("  []", expected, actual));
    }

    /** Compares the status and the headers that a client uses. */
    @Test
    void comparesStatusAndHeaders() throws IOException {
        Answer moved = new Answer(302, new TreeMap<>(Map.of("location", List.of("/a"), "server", List.of("old"))),
                Body.of(new byte[0]), null);
        Answer other = new Answer(301, new TreeMap<>(Map.of("location", List.of("/b"), "server", List.of("new"))),
                Body.of(new byte[0]), null);

        assertEquals(List.of(new Difference("status", "302", "301"), new Difference("header location", "/a", "/b")),
                with("  []").compare(REQUEST, moved, other));
    }

    /** Ignores the case and the spaces of a type, and the charset of JSON only. */
    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "application/json;charset=UTF-8 | application/json | 0",
            "text/csv; charset=UTF-8 | text/csv;charset=utf-8 | 0",
            "text/csv;charset=UTF-8 | text/csv | 1",
            "application/json;charset=ISO-8859-1 | application/json | 1"})
    void comparesTypes(String expected, String actual, int differences) throws IOException {
        assertEquals(differences,
                with("  []").compare(REQUEST, answer(200, expected, "1"), answer(200, actual, "1")).size());
    }

    /** Shows the error when the new version does not answer. */
    @Test
    void showsThatThereWasNoAnswer() throws IOException {
        Answer none = new Answer(0, new TreeMap<>(), Body.of(new byte[0]), "ConnectException");

        assertEquals(new Difference("status", "200", "no answer: ConnectException"),
                with("  []").compare(REQUEST, answer(200, "text/plain", ""), none).getFirst());
    }

    /** Finds the first line that is different in a text, also when one text ends before. */
    @ParameterizedTest
    @CsvSource(delimiter = '|', nullValues = "none", value = {
            "a;b;c | a;x;c | 2 | b | x",
            "a;b | a;b;c | 3 | none | c",
            "a;b;c | a;b | 3 | c | none"})
    void findsTheLineOfATextThatIsDifferent(String expected, String actual, int line, String before, String after)
            throws IOException {
        assertEquals(List.of(new Difference("body line " + line, before, after)), with("  []").compare(REQUEST,
                answer(200, "text/csv", expected.replace(';', '\n')), answer(200, "text/csv", actual.replace(';', '\n'))));
    }

    /** Sees a field that is there twice. */
    @Test
    void seesARepeatedField() throws IOException {
        assertEquals(1, json("  []", "{\"total\":1,\"total\":2}", "{\"total\":2}").size());
    }

    /** Compares JSON that is not valid as text. */
    @Test
    void comparesBrokenJsonAsText() throws IOException {
        assertEquals(List.of(new Difference("body line 1", "{oops", "{}")), json("  []", "{oops", "{}"));
        assertEquals(List.of(), json("  []", "", ""));
    }

    /** Compares other content byte by byte. */
    @Test
    void comparesBytes() throws IOException {
        Answer image = new Answer(200, new TreeMap<>(), Body.of(new byte[]{-1, 2}), null);
        Answer other = new Answer(200, new TreeMap<>(), Body.of(new byte[]{-1, 3}), null);

        assertEquals(List.of(), with("  []").compare(REQUEST, image, image));
        assertEquals(List.of(new Difference("body", "2 bytes, not UTF-8", "2 bytes, not UTF-8")),
                with("  []").compare(REQUEST, image, other));
    }

    /** Shortens long values and long lists of differences. */
    @Test
    void keepsTheReportShort() throws IOException {
        String many = "[" + "1,".repeat(29) + "1]";

        List<Difference> differences = json("  []", many, many.replace('1', '2'));

        assertEquals(21, differences.size());
        assertEquals("and 10 more", differences.getLast().where());
        assertEquals(203, json("  []", "\"" + "a".repeat(500) + "\"", "1").getFirst().expected().length());
    }

    /** Ignores a value that a rule names, and still sees that it is gone. */
    @Test
    void ignoresAValue() throws IOException {
        String rule = "  - {name: r, why: w, json: '/items/*/created', action: ignore-value}\n";

        assertEquals(List.of(), json(rule, "{\"items\":[{\"created\":1}]}", "{\"items\":[{\"created\":\"x\"}]}"));
        assertEquals("body /items/0/created",
                json(rule, "{\"items\":[{\"created\":1}]}", "{\"items\":[{}]}").getFirst().where());
        assertEquals("body /items/0/created",
                json(rule, "{\"items\":[{\"created\":1}]}", "{\"items\":[{\"created\":null}]}").getFirst().where());
        assertEquals("body /created", json(rule, "{\"created\":1}", "{\"created\":2}").getFirst().where());
    }

    /** Finds a field at any depth. */
    @Test
    void ignoresAValueAtAnyDepth() throws IOException {
        assertEquals(List.of(), json("  - {name: r, why: w, json: '/**/id', action: ignore-value}\n",
                "{\"id\":1,\"a\":[{\"id\":2,\"b\":{\"id\":3}}]}", "{\"id\":4,\"a\":[{\"id\":5,\"b\":{\"id\":6}}]}"));
    }

    /** Ignores the order of a list, and not its content. */
    @Test
    void ignoresTheOrder() throws IOException {
        String rule = "  - {name: r, why: w, json: '/', action: ignore-order}\n";

        assertEquals(List.of(), json(rule, "[{\"a\":2},{\"a\":1}]", "[{\"a\":1},{\"a\":2}]"));
        assertEquals(1, json(rule, "[1,2]", "[1,3]").size());
        assertEquals(List.of(), json(rule, "{\"a\":1}", "{\"a\":1}"));
    }

    /** Replaces a part of a text, in JSON values and in other content. */
    @Test
    void replacesAPartOfAText() throws IOException {
        String rule = "  - {name: r, why: w, text: 'at \\d+:\\d+', replace: at TIME}\n";

        assertEquals(List.of(), json(rule, "{\"a\":\"at 10:15\"}", "{\"a\":\"at 11:20\"}"));
        assertEquals(List.of(), with(rule).compare(REQUEST, answer(200, "text/plain", "at 1:1 ok"),
                answer(200, "text/plain", "at 2:2 ok")));
        assertEquals(1, json(rule, "{\"a\":\"at 10:15\"}", "{\"a\":\"at noon\"}").size());
    }

    /** Leaves out the page of the old server, but not its status nor an answer of the application. */
    @Test
    void ignoresABody() throws IOException {
        AnswerComparator comparator = with("  - {name: r, why: w, status: 401, text: '^<html>', action: ignore-body}\n");
        Answer page = answer(401, "text/html", "<html>old");

        assertEquals(List.of(), comparator.compare(REQUEST, page, answer(401, JSON, "{}")));
        assertEquals(List.of(new Difference("status", "401", "403")),
                comparator.compare(REQUEST, page, answer(403, JSON, "{}")));
        assertEquals(2, comparator.compare(REQUEST, answer(200, "text/html", "<html>old"), answer(200, JSON, "{}")).size());
        assertEquals(2, comparator.compare(REQUEST, answer(401, JSON, "{}"), page).size());
        assertEquals(Map.of("r", 2), comparator.uses());
    }

    /** Uses a rule only for the requests that it names, and counts how often it changed something. */
    @Test
    void usesARuleForItsRequests() throws IOException {
        AnswerComparator comparator = with("""
                  - {name: mine, why: w, request: 'GET /orders.*', json: /a, action: ignore-value}
                  - {name: other, why: w, request: 'GET /customers', json: /b, action: ignore-value}
                """);

        List<Difference> differences =
                comparator.compare(REQUEST, answer(200, JSON, "{\"a\":1,\"b\":1}"), answer(200, JSON, "{\"a\":2,\"b\":2}"));

        assertEquals(List.of("body /b"), differences.stream().map(Difference::where).toList());
        assertEquals(Map.of("mine", 2, "other", 0), comparator.uses());
    }

    /** Compares other headers when the file names them. */
    @Test
    void comparesTheHeadersOfTheFile() throws IOException {
        Rules rules = Rules.read(Files.writeString(directory.resolve("r.yaml"), "headers: [Server]\nrules: []\n"));
        Answer before = new Answer(200, new TreeMap<>(Map.of("server", List.of("a"), "location", List.of("x"))),
                Body.of(new byte[0]), null);
        Answer after = new Answer(200, new TreeMap<>(Map.of("server", List.of("b"))), Body.of(new byte[0]), null);

        assertEquals(List.of(new Difference("header server", "a", "b")),
                new AnswerComparator(rules).compare(REQUEST, before, after));
    }
}
