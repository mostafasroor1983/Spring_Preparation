package com.fintech.security;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.web.client.RestClient;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Real HTTP server, because MockMvc never performs the servlet ERROR dispatch to /error.
 *
 * <p>Regression: Spring Security 6 authorises every dispatcher type. The catch-all chain required authentication for
 * the ERROR dispatch, so any error on a PUBLIC endpoint (404, malformed JSON 400, validation 400) reached the client
 * as 401: "bad credentials" for what was really bad input.</p>
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class ErrorDispatchTest {

    @Value("${local.server.port}") int port;

    private int status(String method, String path, String json) {
        var spec = RestClient.create("http://localhost:" + port).method(org.springframework.http.HttpMethod.valueOf(method)).uri(path);
        if (json != null) spec = spec.contentType(MediaType.APPLICATION_JSON).body(json);
        return spec.exchange((req, res) -> res.getStatusCode().value());
    }

    @Test
    void errorsOnPublicEndpointsKeepTheirRealStatus() {
        assertThat(status("GET", "/api/public/does-not-exist", null)).isEqualTo(404);
        assertThat(status("POST", "/api/public/auth/login", "{\"username\":")).isEqualTo(400);           // malformed JSON
        assertThat(status("POST", "/api/public/auth/login", "{\"username\":\"\",\"password\":\"\"}")).isEqualTo(400); // @NotBlank
    }

    @Test
    void authenticationFailuresAreStill401() {
        assertThat(status("POST", "/api/public/auth/login", "{\"username\":\"nobody\",\"password\":\"x\"}")).isEqualTo(401);
        assertThat(status("GET", "/api/payments/42", null)).isEqualTo(401);                                     // no token
        assertThat(HttpStatusCode.valueOf(status("GET", "/api/admin/anything", null)).is4xxClientError()).isTrue();
    }
}
