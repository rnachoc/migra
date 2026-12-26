package io.github.rnachoc.migra.verifier.traffic;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.sun.net.httpserver.HttpServer;
import io.github.rnachoc.migra.verifier.VerifierException;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Tests the requests over a real connection to a small server.
 *
 * @author Ignacio Rodriguez Caro
 */
class HttpSenderTest {

    @TempDir
    private Path directory;
    private HttpServer server;
    private HttpSender sender;

    /** Starts a server that answers with what it got. */
    @BeforeEach
    void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/echo", exchange -> {
            String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            byte[] answer = String.join("|", exchange.getRequestMethod(), exchange.getRequestURI().toString(),
                    String.valueOf(exchange.getRequestHeaders().get("Authorization")),
                    String.valueOf(exchange.getRequestHeaders().get("Accept")),
                    String.valueOf(exchange.getRequestHeaders().get("Content-Type")), body).getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Set-Cookie", "JSESSIONID=secret-1; Path=/; HttpOnly");
            exchange.getResponseHeaders().add("X-Two", "a");
            exchange.getResponseHeaders().add("X-Two", "b");
            exchange.sendResponseHeaders(200, answer.length);
            exchange.getResponseBody().write(answer);
            exchange.close();
        });
        server.createContext("/moved", exchange -> {
            exchange.getResponseHeaders().add("Location", "/echo");
            exchange.sendResponseHeaders(302, -1);
            exchange.close();
        });
        server.createContext("/broken", exchange -> {
            throw new IOException("closes the connection");
        });
        server.start();
        Path users = Files.writeString(directory.resolve("users"), "boss=one,ROLE_ADMIN\n");
        sender = new HttpSender("http://127.0.0.1:" + server.getAddress().getPort(), Users.read(users));
    }

    /** Stops the server. */
    @AfterEach
    void stop() {
        sender.close();
        server.stop(0);
    }

    /** Makes a request without a body. */
    private static Request get(String path, String user) {
        return new Request("1", "GET", path, user, null, null, null, "test");
    }

    /** Sends the method, the path, the user, the types and the body. */
    @Test
    void sendsEveryPartOfARequest() {
        Answer answer = sender.send(new Request("1", "PUT", "/echo/a%20b?c=%C3%B1", "boss", "application/xml",
                "text/plain", Body.of("hola".getBytes(StandardCharsets.UTF_8)), "test"));

        assertEquals(200, answer.status());
        assertEquals("PUT|/echo/a%20b?c=%C3%B1|[Basic Ym9zczpvbmU=]|[application/xml]|[text/plain]|hola",
                answer.body().text());
    }

    /** Sends no user and any type when the request has none. */
    @Test
    void sendsNothingThatIsNotInTheRequest() {
        assertEquals("GET|/echo|null|[*/*]|null|", sender.send(get("/echo", null)).body().text());
    }

    /** Keeps the headers with names in lower case, hides the value of a cookie and leaves out the date. */
    @Test
    void recordsTheHeaders() {
        Answer answer = sender.send(get("/echo", null));

        assertEquals(List.of("JSESSIONID=*; Path=/; HttpOnly"), answer.headers().get("set-cookie"));
        assertEquals(List.of("a", "b"), answer.headers().get("x-two"));
        assertFalse(answer.headers().containsKey("date"));
    }

    /** Sees a cookie that lost its value. */
    @Test
    void seesAnEmptyCookie() {
        server.createContext("/logout", exchange -> {
            exchange.getResponseHeaders().add("Set-Cookie", "remember=; Path=/");
            exchange.sendResponseHeaders(204, -1);
            exchange.close();
        });

        assertEquals(List.of("remember=; Path=/"), sender.send(get("/logout", null)).headers().get("set-cookie"));
    }

    /** Does not wait forever for the rest of an answer. */
    @Test
    void givesUpOnHalfAnAnswer() {
        server.createContext("/half", exchange -> {
            exchange.sendResponseHeaders(200, 100);
            exchange.getResponseBody().write(1);
            exchange.getResponseBody().flush();
        });
        try (HttpSender impatient = new HttpSender("http://127.0.0.1:" + server.getAddress().getPort(), Users.none(),
                Duration.ofMillis(300))) {
            assertEquals("TimeoutException", impatient.send(get("/half", null)).error());
        }
    }

    /** Records a redirect instead of following it. */
    @Test
    void doesNotFollowRedirects() {
        Answer answer = sender.send(get("/moved", null));

        assertEquals(302, answer.status());
        assertEquals(List.of("/echo"), answer.headers().get("location"));
    }

    /** Records that there was no answer. */
    @Test
    void recordsALostConnection() {
        Answer answer = sender.send(get("/broken", null));

        assertEquals(0, answer.status());
        assertTrue(answer.error().endsWith("Exception"), answer.error());
    }

    /** Waits for the application and gives up in the end. */
    @Test
    void waitsForTheApplication() {
        sender.waitUntilReady("/echo", Duration.ofSeconds(5));

        assertThrows(VerifierException.class, () -> sender.waitUntilReady("/moved", Duration.ofMillis(1)));
    }
}
