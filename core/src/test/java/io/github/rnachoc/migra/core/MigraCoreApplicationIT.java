package io.github.rnachoc.migra.core;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.env.Environment;

/**
 * Starts the real application on a random port and calls it over HTTP.
 * Reads the port from the environment so the test does not depend on test-only helper classes.
 *
 * @author Ignacio Rodriguez Caro
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class MigraCoreApplicationIT {

    private final HttpClient http = HttpClient.newHttpClient();

    @Autowired
    private Environment environment;

    /** The status is JSON with the name and the phase. */
    @Test
    void statusEndpointAnswersWithPhaseZero() throws Exception {
        HttpResponse<String> response = get("/api/v1/status");

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.body()).contains("\"service\":\"migra-core\"").contains("\"phase\":0");
    }

    /** The service is healthy without any other service around. */
    @Test
    void healthEndpointIsUp() throws Exception {
        HttpResponse<String> response = get("/actuator/health");

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.body()).contains("\"status\":\"UP\"");
    }

    /** Calls the running application. */
    private HttpResponse<String> get(String path) throws Exception {
        String port = environment.getRequiredProperty("local.server.port");
        HttpRequest request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path)).GET().build();
        return http.send(request, HttpResponse.BodyHandlers.ofString());
    }
}
