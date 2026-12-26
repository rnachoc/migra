package io.github.rnachoc.migra.verifier.traffic;

import io.github.rnachoc.migra.verifier.VerifierException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * Sends requests one after another over HTTP/1.1. A redirect is an answer to record, so it is never followed, and
 * cookies are never sent back.
 *
 * @author Ignacio Rodriguez Caro
 */
public final class HttpSender implements Sender, AutoCloseable {

    private static final Duration TIMEOUT = Duration.ofSeconds(30);
    private static final Duration PAUSE = Duration.ofMillis(500);
    private static final long MAX_BODY_BYTES = 10_485_760;

    private final HttpClient client;
    private final String baseUrl;
    private final Users users;
    private final Duration timeout;

    /** Creates a sender for the application at a URL without a slash at the end. */
    public HttpSender(String baseUrl, Users users) {
        this(baseUrl, users, TIMEOUT);
    }

    /** Creates a sender with another limit for each answer. */
    HttpSender(String baseUrl, Users users, Duration timeout) {
        this.baseUrl = baseUrl;
        this.users = users;
        this.timeout = timeout;
        this.client = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1)
                .followRedirects(HttpClient.Redirect.NEVER).connectTimeout(timeout).build();
    }

    /** Waits until a path answers with success, or fails when the time is over. */
    public void waitUntilReady(String path, Duration limit) {
        Request probe = new Request("ready", "GET", path, null, null, null, null, "waits for the start");
        long end = System.nanoTime() + limit.toNanos();
        while (!send(probe).succeeded()) {
            if (System.nanoTime() > end) {
                throw new VerifierException("the application did not answer at " + path + " in " + limit.toSeconds() + " s");
            }
            try {
                Thread.sleep(PAUSE);
            } catch (InterruptedException e) {
                throw interrupted(e);
            }
        }
    }

    @Override
    public Answer send(Request request) {
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(baseUrl + request.path()))
                .method(request.method(), request.body() == null ? BodyPublishers.noBody()
                        : BodyPublishers.ofByteArray(request.body().bytes()))
                .header("Accept", request.accept() == null ? "*/*" : request.accept());
        if (request.contentType() != null) {
            builder.header("Content-Type", request.contentType());
        }
        if (request.user() != null) {
            builder.header("Authorization", users.authorization(request.user()));
        }
        // The timeout of a request ends with the headers. This one is for the whole answer.
        CompletableFuture<HttpResponse<byte[]>> pending = client.sendAsync(builder.build(),
                BodyHandlers.limiting(BodyHandlers.ofByteArray(), MAX_BODY_BYTES));
        try {
            HttpResponse<byte[]> response = pending.get(timeout.toMillis(), TimeUnit.MILLISECONDS);
            return Answer.of(response.statusCode(), response.headers(), response.body());
        } catch (ExecutionException e) {
            return Answer.none(e.getCause());
        } catch (TimeoutException e) {
            pending.cancel(true);
            return Answer.none(e);
        } catch (InterruptedException e) {
            throw interrupted(e);
        }
    }

    /** Keeps the interruption and turns it into an error of this program. */
    private static VerifierException interrupted(InterruptedException e) {
        Thread.currentThread().interrupt();
        return new VerifierException("interrupted", e);
    }

    @Override
    public void close() {
        client.close();
    }
}
