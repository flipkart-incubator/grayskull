package com.flipkart.grayskull.configuration;

import com.flipkart.grayskull.TestGrayskullApplication;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.ActiveProfiles;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Runs against the real embedded Tomcat (MockMvc skips Tomcat), to check that Tomcat lets an encoded "/" in the
 * path through to Spring instead of rejecting it with a 400. Requests are unauthenticated, so a request that gets
 * past Tomcat and the firewall ends with 401 from Spring Security.
 */
@SpringBootTest(classes = TestGrayskullApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class EncodedSlashTomcatIntegrationTest {

    @LocalServerPort
    private int port;

    private final HttpClient httpClient = HttpClient.newHttpClient();

    private int statusOf(String rawPath) throws Exception {
        HttpRequest request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + rawPath)).GET().build();
        return httpClient.send(request, HttpResponse.BodyHandlers.discarding()).statusCode();
    }

    @Test
    void encodedSlashInSecretNameReachesTheApplication() throws Exception {
        assertThat(statusOf("/v1/projects/p1/secrets/authn-Prod-http:%2F%2F10.47.1.68:80-cl26/data")).isEqualTo(401);
        assertThat(statusOf("/v1/projects/p1/secrets/team%2Fdb-password")).isEqualTo(401);
    }

    @Test
    void rawDoubleSlashIsStillRejected() throws Exception {
        assertThat(statusOf("/v1/projects/p1/secrets/authn-Prod-http://10.47.1.68:80-cl26/data")).isEqualTo(400);
    }

    @Test
    void encodedDotDotIsStillRejected() throws Exception {
        assertThat(statusOf("/v1/projects/p1/secrets/%2e%2e%2Fother/data")).isEqualTo(400);
    }
}
