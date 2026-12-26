package io.github.rnachoc.migra.shadow;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import io.github.rnachoc.migra.verifier.traffic.Answer;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.SequenceInputStream;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.util.Locale;

/**
 * Gives each client the answer of the old version, and the mirror a copy of the request. Whatever happens to the new
 * version, the client does not notice.
 *
 * @author Ignacio Rodriguez Caro
 */
final class ProxyHandler implements HttpHandler {

    private static final int BAD_GATEWAY = 502;

    private final Upstream legacy;
    private final Mirror mirror;
    private final int maxBody;
    private final WriteOrder order = new WriteOrder();

    /** Creates it. A request or an answer with a bigger body still works, but the mirror does not get it. */
    ProxyHandler(Upstream legacy, Mirror mirror, int maxBody) {
        this.legacy = legacy;
        this.mirror = mirror;
        this.maxBody = maxBody;
    }

    @Override
    public void handle(HttpExchange exchange) throws IOException {
        try (exchange) {
            InputStream sent = exchange.getRequestBody();
            byte[] body = sent.readNBytes(maxBody + 1);
            Call call = new Call(exchange.getRequestMethod(), exchange.getRequestURI().toString(),
                    exchange.getRequestHeaders(), body);
            WriteOrder.Start start = order.start(call.writes());
            HttpResponse<InputStream> response;
            byte[] answer;
            try {
                response = legacy.send(call, body.length > maxBody
                        ? BodyPublishers.ofInputStream(() -> new SequenceInputStream(new ByteArrayInputStream(body), sent))
                        : BodyPublishers.ofByteArray(body));
                // Before the client gets the last byte, so that its next request does not look like one at the same time.
                answer = response.body().readNBytes(maxBody + 1);
            } catch (IOException _) {
                order.end(start, _ -> mirror.skip(call));
                exchange.sendResponseHeaders(BAD_GATEWAY, -1);
                return;
            } catch (InterruptedException _) {
                Thread.currentThread().interrupt();
                order.end(start, _ -> mirror.skip(call));
                return;
            }
            if (body.length > maxBody || answer.length > maxBody) {
                order.end(start, _ -> mirror.skip(call));
            } else {
                Answer expected = Answer.of(response.statusCode(), response.headers(), answer);
                order.end(start, uncertain -> mirror.add(new Mirrored(call, expected, uncertain)));
            }
            reply(exchange, response, answer);
        }
    }

    /** Sends the answer of the old version to the client. */
    private static void reply(HttpExchange exchange, HttpResponse<InputStream> response, byte[] start) throws IOException {
        response.headers().map().forEach((name, values) -> {
            if (!Upstream.NOT_FORWARDED.contains(name.toLowerCase(Locale.ROOT))) {
                exchange.getResponseHeaders().put(name, values);
            }
        });
        try (InputStream rest = response.body()) {
            boolean empty = start.length == 0;
            if (empty && "HEAD".equals(exchange.getRequestMethod())) {
                response.headers().firstValue("content-length")
                        .ifPresent(length -> exchange.getResponseHeaders().set("Content-Length", length));
            }
            // Zero means that the length is not known, and -1 that there is no body.
            long length = response.headers().firstValueAsLong("content-length").orElse(0);
            exchange.sendResponseHeaders(response.statusCode(), empty ? -1 : length);
            if (!empty) {
                try (OutputStream out = exchange.getResponseBody()) {
                    out.write(start);
                    rest.transferTo(out);
                }
            }
        }
    }
}
