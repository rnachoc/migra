package io.github.rnachoc.migra.verifier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.sun.net.httpserver.HttpServer;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.PrintStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.web.bind.annotation.GetMapping;

/**
 * Tests the four commands together against a small server.
 *
 * @author Ignacio Rodriguez Caro
 */
class VerifierApplicationTest {

    @TempDir
    private Path directory;
    private final ByteArrayOutputStream out = new ByteArrayOutputStream();
    private final ByteArrayOutputStream err = new ByteArrayOutputStream();
    private HttpServer server;

    /** The controller whose class file is explored. */
    static class Pages {

        /** Always answers the same. */
        @GetMapping("/fixed")
        String fixed() {
            return "";
        }

        /** Always answers the same too. */
        @GetMapping("/other")
        String other() {
            return "";
        }

        /** Is not in the server. */
        @GetMapping("/missing")
        String missing() {
            return "";
        }
    }

    /** Starts the server and writes the files that the commands read. */
    @BeforeEach
    void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        serve("/fixed", "same");
        serve("/other", "constant");
        server.start();
        Path classes = Files.createDirectory(directory.resolve("classes"));
        try (InputStream in = Pages.class.getResourceAsStream("VerifierApplicationTest$Pages.class")) {
            Files.copy(in, classes.resolve("Pages.class"));
        }
        Files.writeString(directory.resolve("rules.yaml"), "rules: []\n");
    }

    /** Answers every request to a path, and to what is below, with a text. */
    private void serve(String path, String text) {
        server.createContext(path, exchange -> {
            byte[] body = text.getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, "HEAD".equals(exchange.getRequestMethod()) ? -1 : body.length);
            if (!"HEAD".equals(exchange.getRequestMethod())) {
                exchange.getResponseBody().write(body);
            }
            exchange.close();
        });
    }

    /** Stops the server. */
    @AfterEach
    void stop() {
        server.stop(0);
    }

    /** Returns the path of a file for the command line. */
    private String file(String name) {
        return directory.resolve(name).toString();
    }

    /** Runs a command. */
    private int run(String... arguments) {
        return VerifierApplication.run(arguments, new PrintStream(out, true, StandardCharsets.UTF_8),
                new PrintStream(err, true, StandardCharsets.UTF_8));
    }

    /** Runs a command that needs the server. */
    private int runOnServer(String... arguments) {
        List<String> all = new ArrayList<>(List.of(arguments));
        all.addAll(List.of("--base-url", "http://127.0.0.1:" + server.getAddress().getPort(), "--ready", "/fixed"));
        return run(all.toArray(String[]::new));
    }

    /** Records, replays twice, marks what is not stable and compares. */
    @Test
    void goesFromTheRecordingToTheReport() throws IOException {
        assertEquals(0, runOnServer("explore", "--classes", file("classes"), "--recording", file("rec"), "--coverage",
                file("coverage.json")), err::toString);
        assertTrue(out.toString().contains("2 of 3 operations with a success\nno success: GET /missing"), out.toString());
        assertEquals(0, runOnServer("replay", "--recording", file("rec"), "--out", file("one")));
        List<String> lines = new ArrayList<>(Files.readAllLines(directory.resolve("one")));
        lines.add(lines.removeLast().replace("constant", "something else"));
        Files.write(directory.resolve("two"), lines);

        assertEquals(0, run("baseline", "--recording", file("rec"), "--replays", file("one") + "," + file("two"),
                "--rules", file("rules.yaml"), "--out", file("baseline")), err::toString);
        assertTrue(out.toString().contains("GET /other (replay 2 is different: body line 1)"), out.toString());

        assertEquals(0, run("compare", "--baseline", file("baseline"), "--replay", file("one"), "--rules",
                file("rules.yaml"), "--out", file("report.json")), err::toString);
        assertTrue(Files.readString(directory.resolve("report.json")).contains("\"different\" : 0"));
    }

    /** Ends with another status when the new version is different, and says where. */
    @Test
    void findsADifference() throws IOException {
        runOnServer("explore", "--classes", file("classes"), "--recording", file("rec"), "--coverage", file("c.json"));
        run("baseline", "--recording", file("rec"), "--replays", file("rec"), "--rules", file("rules.yaml"), "--out",
                file("baseline"));
        Files.writeString(directory.resolve("new"), Files.readString(directory.resolve("rec"))
                .replace("\"text\":\"same\"", "\"text\":\"new\""));

        assertEquals(VerifierApplication.DIFFERENT, run("compare", "--baseline", file("baseline"), "--replay", file("new"),
                "--rules", file("rules.yaml"), "--out", file("report.json")));
        assertTrue(out.toString().contains("different: 0001 GET /fixed (body line 1)"), out.toString());
        assertTrue(Files.readString(directory.resolve("report.json")).contains("\"expected\" : \"same\""));
    }

    /** Does not compare a replay of another scenario. */
    @Test
    void refusesAReplayOfOtherRequests() throws IOException {
        runOnServer("explore", "--classes", file("classes"), "--recording", file("rec"), "--coverage", file("c.json"));
        List<String> lines = Files.readAllLines(directory.resolve("rec"));
        Files.write(directory.resolve("short"), lines.subList(1, lines.size()));

        assertEquals(VerifierApplication.FAILED, run("compare", "--baseline", file("rec"), "--replay", file("short"),
                "--rules", file("rules.yaml"), "--out", file("report.json")));
        assertFalse(Files.exists(directory.resolve("report.json")));
    }

    /** Fails when nothing works, instead of recording only errors. */
    @Test
    void refusesARecordingWithoutASuccess() throws IOException {
        Files.delete(directory.resolve("classes").resolve("Pages.class"));

        assertEquals(VerifierApplication.FAILED, runOnServer("explore", "--classes", file("classes"), "--recording",
                file("rec"), "--coverage", file("c.json")));
    }

    /** Ends as failed, and not as different, when something unexpected happens. */
    @Test
    void endsAsFailedOnAnUnexpectedError() {
        assertEquals(VerifierApplication.FAILED, runOnServer("explore", "--classes", file("classes"), "--users",
                file("no-users"), "--recording", file("rec"), "--coverage", file("c.json")));
        assertTrue(err.toString().contains("unexpected error"), err.toString());
    }

    /** Explains a wrong command line in one line, without a stack trace. */
    @ParameterizedTest
    @ValueSource(strings = {"", "fly", "compare --baseline", "compare baseline x", "compare --rules a --rules b",
            "compare --out x"})
    void refusesAWrongCommand(String line) {
        assertEquals(VerifierApplication.FAILED, run(line.split(" ")));
        assertTrue(err.toString().startsWith("verifier: "), err.toString());
        assertEquals(1, err.toString().lines().count());
    }
}
