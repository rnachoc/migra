package io.github.rnachoc.migra.shadow;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublisher;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;
import java.time.Duration;
import java.util.Locale;
import java.util.Set;

/**
 * One of the two versions of the application. It gets each request as the client sent it.
 *
 * @author Ignacio Rodriguez Caro
 */
final class Upstream implements AutoCloseable {

    /** They belong to one connection, or the HTTP client writes them itself. */
    static final Set<String> NOT_FORWARDED = Set.of("connection", "content-length", "expect", "host", "http2-settings",
            "keep-alive", "proxy-authenticate", "proxy-authorization", "proxy-connection", "te", "trailer",
            "transfer-encoding", "upgrade");

    private final HttpClient client;
    private final String baseUrl;
    private final Duration timeout;

    /** Creates the client of the version at a URL without a slash at the end. */
    Upstream(String baseUrl, Duration timeout) {
        this.baseUrl = baseUrl;
        this.timeout = timeout;
        this.client = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1)
                .followRedirects(HttpClient.Redirect.NEVER).connectTimeout(timeout).build();
    }

    /** Sends a request. The timeout is for the start of the answer. The caller reads and closes the body. */
    HttpResponse<InputStream> send(Call call, BodyPublisher body) throws IOException, InterruptedException {
        HttpRequest.Builder request;
        try {
            request = HttpRequest.newBuilder(URI.create(baseUrl + call.target())).timeout(timeout)
                    .method(call.method(), body);
        } catch (IllegalArgumentException e) {
            throw new IOException("the address is not valid", e);
        }
        call.headers().forEach((name, values) -> {
            if (!NOT_FORWARDED.contains(name.toLowerCase(Locale.ROOT))) {
                values.forEach(value -> request.header(name, value));
            }
        });
        return client.send(request.build(), BodyHandlers.ofInputStream());
    }

    @Override
    public void close() {
        client.shutdownNow();
    }
}
