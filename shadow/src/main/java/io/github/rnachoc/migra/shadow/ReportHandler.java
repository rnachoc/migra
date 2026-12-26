package io.github.rnachoc.migra.shadow;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import java.io.IOException;
import java.util.List;
import tools.jackson.databind.json.JsonMapper;

/**
 * Answers with the numbers and the decision. It has a port of its own, which the clients of the application do not get.
 *
 * @author Ignacio Rodriguez Caro
 */
final class ReportHandler implements HttpHandler {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final Mirror mirror;
    private final PromotionPolicy policy;

    /** The whole answer. */
    private record Report(PromotionPolicy.Decision decision, PromotionPolicy policy, long usedPercent,
                          List<String> unusedOperations, Traffic traffic) {
    }

    /** Creates it for one mirror. */
    ReportHandler(Mirror mirror, PromotionPolicy policy) {
        this.mirror = mirror;
        this.policy = policy;
    }

    @Override
    public void handle(HttpExchange exchange) throws IOException {
        try (exchange) {
            Traffic traffic = mirror.traffic();
            byte[] body = JSON.writerWithDefaultPrettyPrinter().writeValueAsBytes(new Report(policy.decide(traffic), policy,
                    traffic.usedPercent(), traffic.unusedOperations(), traffic));
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
        }
    }
}
