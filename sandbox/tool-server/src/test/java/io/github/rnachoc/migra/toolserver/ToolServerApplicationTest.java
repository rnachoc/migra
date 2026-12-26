package io.github.rnachoc.migra.toolserver;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.PipedInputStream;
import java.io.PipedOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The protocol: JSON-RPC lines over stdin and stdout, as an MCP client sends them.
 *
 * @author Ignacio Rodriguez Caro
 */
class ToolServerApplicationTest {

    private static final String INITIALIZE = """
            {"jsonrpc":"2.0","id":1,"method":"initialize","params":{"protocolVersion":"2025-06-18",\
            "capabilities":{},"clientInfo":{"name":"test","version":"1"}}}""";

    @TempDir
    Path step;

    /** The transport of the SDK stops reading after such a message, so the server has to end too. */
    @ParameterizedTest
    @ValueSource(strings = {"this is not JSON\n", "{\"jsonrpc\":\"2.0\"}\n", "LARGE"})
    void stopsAfterAMessageThatCannotBeRead(String message) throws Exception {
        for (String directory : List.of("workspace", "jobs/in", "jobs/out", "runs", "audit")) {
            Files.createDirectories(step.resolve(directory));
        }
        String input = message.equals("LARGE") ? "x".repeat(2 * 1024 * 1024) : message;
        PipedInputStream serverInput = new PipedInputStream(4 * 1024 * 1024);
        try (PipedOutputStream client = new PipedOutputStream(serverInput)) {
            client.write(input.getBytes(StandardCharsets.UTF_8));
            client.flush();
            assertTimeoutPreemptively(Duration.ofSeconds(20), () -> ToolServerApplication.serve(
                    step, "step-1", Duration.ofSeconds(5), serverInput, OutputStream.nullOutputStream()));
        }
    }

    /** A whole session: greeting, list of tools, a good call, two bad ones, and the end of the input. */
    @Test
    void servesTheToolsAndStopsWhenTheClientLeaves() throws Exception {
        for (String directory : List.of("workspace", "jobs/in", "jobs/out", "runs", "audit")) {
            Files.createDirectories(step.resolve(directory));
        }
        Files.writeString(step.resolve("workspace/pom.xml"), "<project/>\n");
        PipedInputStream serverInput = new PipedInputStream(1 << 16);
        PipedOutputStream client = new PipedOutputStream(serverInput);
        PipedInputStream clientInput = new PipedInputStream(1 << 16);
        PipedOutputStream serverOutput = new PipedOutputStream(clientInput);

        Thread server = Thread.ofPlatform().daemon().start(
                () -> ToolServerApplication.serve(step, "step-1", Duration.ofSeconds(5), serverInput, serverOutput));
        BufferedReader answers = new BufferedReader(new InputStreamReader(clientInput, StandardCharsets.UTF_8));

        assertTimeoutPreemptively(Duration.ofSeconds(30), () -> {
            JsonNode initialized = ask(client, answers, INITIALIZE);
            assertEquals("migra-tool-server", initialized.at("/result/serverInfo/name").asString());
            send(client, "{\"jsonrpc\":\"2.0\",\"method\":\"notifications/initialized\"}");

            JsonNode tools = ask(client, answers, "{\"jsonrpc\":\"2.0\",\"id\":2,\"method\":\"tools/list\"}").at("/result/tools");
            List<String> names = new ArrayList<>();
            tools.forEach(tool -> {
                names.add(tool.get("name").asString());
                assertEquals(false, tool.at("/inputSchema/additionalProperties").asBoolean(true), tool::toString);
            });
            assertEquals(7, names.size(), names::toString);

            JsonNode read = ask(client, answers, call(3, "read_file", "{\"path\":\"pom.xml\"}"));
            assertEquals("pom.xml, lines 1 to 1 of 1\n1\t<project/>", read.at("/result/content/0/text").asString());
            JsonNode outside = ask(client, answers, call(4, "read_file", "{\"path\":\"../audit\"}"));
            assertTrue(outside.at("/result/isError").asBoolean(), outside::toString);
            JsonNode wrong = ask(client, answers, call(5, "read_file", "{\"path\":[\"pom.xml\"]}"));
            assertTrue(wrong.at("/result/isError").asBoolean(false) || wrong.has("error"), wrong::toString);

            client.close();
            server.join();
        });
    }

    /** Writes a `tools/call` request. */
    private static String call(int id, String tool, String arguments) {
        return "{\"jsonrpc\":\"2.0\",\"id\":%d,\"method\":\"tools/call\",\"params\":{\"name\":\"%s\",\"arguments\":%s}}"
                .formatted(id, tool, arguments);
    }

    /** Sends one line. */
    private static void send(PipedOutputStream client, String message) throws IOException {
        client.write((message + "\n").getBytes(StandardCharsets.UTF_8));
        client.flush();
    }

    /** Sends a request and reads the answer to it. */
    private static JsonNode ask(PipedOutputStream client, BufferedReader answers, String request) throws IOException {
        send(client, request);
        return JsonMapper.builder().build().readTree(answers.readLine());
    }
}
