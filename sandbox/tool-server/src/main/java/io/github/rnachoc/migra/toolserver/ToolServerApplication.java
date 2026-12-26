package io.github.rnachoc.migra.toolserver;

import io.github.rnachoc.migra.toolserver.tool.Parameter;
import io.github.rnachoc.migra.toolserver.tool.Tool;
import io.github.rnachoc.migra.toolserver.tool.ToolResult;
import io.github.rnachoc.migra.toolserver.tool.Toolbox;
import io.modelcontextprotocol.json.McpJsonDefaults;
import io.modelcontextprotocol.json.TypeRef;
import io.modelcontextprotocol.server.McpServer;
import io.modelcontextprotocol.server.McpServerFeatures.SyncToolSpecification;
import io.modelcontextprotocol.server.McpSyncServer;
import io.modelcontextprotocol.server.transport.StdioServerTransportProvider;
import io.modelcontextprotocol.spec.McpSchema;
import io.modelcontextprotocol.spec.McpServerSession;
import io.modelcontextprotocol.spec.McpServerTransport;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Path;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import reactor.core.publisher.Mono;

/**
 * The tool server of one step: MCP over stdin and stdout (ADR 0010). It ends when the client closes stdin.
 *
 * @author Ignacio Rodriguez Caro
 */
public final class ToolServerApplication {

    private static final String NAME = "migra-tool-server";
    private static final String VERSION = "1";
    /** A patch at its limit, escaped as JSON, fits several times. */
    private static final int MAX_MESSAGE_CHARACTERS = 1024 * 1024;

    /** Not used: this class only has static methods. */
    private ToolServerApplication() {}

    /** Starts the server with the step directory, the step id and the time limit of a build in seconds. */
    public static void main(String[] args) {
        if (args.length != 3) {
            System.err.println("usage: tool-server <step-directory> <step-id> <build-timeout-seconds>");
            System.exit(64);
        }
        OutputStream protocol = System.out;
        // A stray print would break the protocol.
        System.setOut(System.err);
        serve(Path.of(args[0]), args[1], Duration.ofSeconds(Long.parseLong(args[2])), System.in, protocol);
        System.exit(0);
    }

    /** Serves the tools until the session ends. The streams are parameters so that a test can be the client. */
    static void serve(Path step, String stepId, Duration buildTimeout, InputStream input, OutputStream output) {
        Toolbox tools = Toolbox.create(step, stepId, buildTimeout);
        CountDownLatch clientLeft = new CountDownLatch(1);
        StdioServerTransportProvider transport = new WatchedTransport(input, output, clientLeft);
        McpSyncServer server = McpServer.sync(transport)
                .serverInfo(NAME, VERSION)
                .capabilities(McpSchema.ServerCapabilities.builder().tools(false).build())
                .tools(tools.tools().stream().map(tool -> specification(tool, tools)).toList())
                .build();
        try {
            clientLeft.await();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        tools.close();
        server.close();
    }

    /** Turns one of our tools into a tool of the MCP library. */
    private static SyncToolSpecification specification(Tool tool, Toolbox tools) {
        McpSchema.Tool description = McpSchema.Tool.builder(tool.name(), schema(tool.parameters()))
                .description(tool.description())
                .build();
        return SyncToolSpecification.builder()
                .tool(description)
                .callHandler((exchange, request) -> {
                    ToolResult result = tools.call(tool.name(), request.arguments() == null ? Map.of() : request.arguments());
                    return McpSchema.CallToolResult.builder().addTextContent(result.text()).isError(result.isError()).build();
                })
                .build();
    }

    /** Writes the JSON schema of the arguments of a tool. Arguments that are not in it are not allowed. */
    private static Map<String, Object> schema(List<Parameter> parameters) {
        Map<String, Object> properties = new LinkedHashMap<>();
        for (Parameter parameter : parameters) {
            properties.put(parameter.name(), switch (parameter.type()) {
                case STRING -> Map.of("type", "string", "maxLength", parameter.maximum(), "description", parameter.description());
                case INTEGER -> Map.of("type", "integer", "minimum", 1, "maximum", parameter.maximum(),
                        "description", parameter.description());
            });
        }
        return Map.of(
                "type", "object",
                "properties", properties,
                "required", parameters.stream().filter(Parameter::required).map(Parameter::name).toList(),
                "additionalProperties", false);
    }

    /**
     * Says when the session ends: the client closed stdin, or sent something that is not a message or is too large.
     * The transport of the SDK only stops reading then, and the process would stay without an answer.
     */
    private static final class WatchedTransport extends StdioServerTransportProvider {

        private final CountDownLatch ended;

        /** Creates the transport. The latch opens when the session ends. */
        WatchedTransport(InputStream input, OutputStream output, CountDownLatch ended) {
            super(McpJsonDefaults.getMapper(), input, output, MAX_MESSAGE_CHARACTERS);
            this.ended = ended;
        }

        /** Puts a {@link WatchedSession} around the transport of each session. */
        @Override
        public void setSessionFactory(McpServerSession.Factory sessions) {
            super.setSessionFactory(transport -> sessions.create(new WatchedSession(transport, ended)));
        }
    }

    /** The transport of a session. It passes everything on, and opens the latch when it is closed. */
    private record WatchedSession(McpServerTransport transport, CountDownLatch ended) implements McpServerTransport {

        /** Closes the transport at once and opens the latch. */
        @Override
        public void close() {
            transport.close();
            ended.countDown();
        }

        /** Closes the transport after the messages that are still on their way, and opens the latch. */
        @Override
        public Mono<Void> closeGracefully() {
            return transport.closeGracefully().doFinally(signal -> ended.countDown());
        }

        /** Passes a message on. */
        @Override
        public Mono<Void> sendMessage(McpSchema.JSONRPCMessage message) {
            return transport.sendMessage(message);
        }

        /** Passes the conversion of a message on. */
        @Override
        public <T> T unmarshalFrom(Object data, TypeRef<T> type) {
            return transport.unmarshalFrom(data, type);
        }

        /** Returns the protocol versions of the real transport. */
        @Override
        public List<String> protocolVersions() {
            return transport.protocolVersions();
        }
    }
}
