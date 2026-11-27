package com.fintech.microservices;

import com.fintech.microservices.p03_sidecar.SidecarProxy;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;

class SidecarProxyTest {

    HttpServer upstream;
    int upstreamPort;
    final HttpClient app = HttpClient.newHttpClient();

    @BeforeEach
    void upstream() throws Exception {
        upstream = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        upstream.createContext("/echo", ex -> {
            byte[] b = ("corr=" + ex.getRequestHeaders().getFirst("X-Correlation-Id") + ";sidecar=" + ex.getRequestHeaders().getFirst("X-Sidecar")).getBytes();
            ex.sendResponseHeaders(200, b.length);
            ex.getResponseBody().write(b);
            ex.close();
        });
        upstream.createContext("/slow", ex -> {
            try { Thread.sleep(2_000); } catch (InterruptedException ignored) { }
            ex.sendResponseHeaders(200, -1);
            ex.close();
        });
        upstream.start();
        upstreamPort = upstream.getAddress().getPort();
    }

    @AfterEach
    void stop() { upstream.stop(0); }

    @Test
    void addsCorrelationIdAndSidecarHeaderTransparently() throws Exception {
        try (SidecarProxy sidecar = new SidecarProxy(URI.create("http://127.0.0.1:" + upstreamPort), Duration.ofMillis(500), 1)) {
            int port = sidecar.start();
            HttpResponse<String> r = app.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/echo")).build(), HttpResponse.BodyHandlers.ofString());
            assertThat(r.statusCode()).isEqualTo(200);
            assertThat(r.body()).matches("corr=[0-9a-f-]{36};sidecar=true");
            assertThat(r.headers().firstValue("X-Correlation-Id")).isPresent();

            HttpResponse<String> withId = app.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/echo"))
                    .header("X-Correlation-Id", "abc-123").build(), HttpResponse.BodyHandlers.ofString());
            assertThat(withId.body()).startsWith("corr=abc-123;");                // propagated, not replaced
        }
    }

    @Test
    void failureInjection_timeoutBecomes504AndDeadUpstreamBecomes502AfterRetries() throws Exception {
        try (SidecarProxy sidecar = new SidecarProxy(URI.create("http://127.0.0.1:" + upstreamPort), Duration.ofMillis(300), 2)) {
            int port = sidecar.start();
            long start = System.nanoTime();
            HttpResponse<String> slow = app.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/slow")).build(), HttpResponse.BodyHandlers.ofString());
            assertThat(slow.statusCode()).isEqualTo(504);
            assertThat((System.nanoTime() - start) / 1_000_000).isLessThan(1_500);
        }
        int deadPort;
        try (ServerSocket s = new ServerSocket(0)) { deadPort = s.getLocalPort(); }   // closed again: nothing listens
        try (SidecarProxy sidecar = new SidecarProxy(URI.create("http://127.0.0.1:" + deadPort), Duration.ofMillis(300), 2)) {
            int port = sidecar.start();
            HttpResponse<String> dead = app.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/echo")).build(), HttpResponse.BodyHandlers.ofString());
            assertThat(dead.statusCode()).isEqualTo(502);
            assertThat(sidecar.upstreamAttempts()).isEqualTo(3);                      // 1 + 2 retries for an idempotent GET

            HttpResponse<String> post = app.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/echo"))
                    .POST(HttpRequest.BodyPublishers.ofString("{}")).build(), HttpResponse.BodyHandlers.ofString());
            assertThat(post.statusCode()).isEqualTo(502);
            assertThat(sidecar.upstreamAttempts()).isEqualTo(4);                      // POST is never retried
        }
    }
}
