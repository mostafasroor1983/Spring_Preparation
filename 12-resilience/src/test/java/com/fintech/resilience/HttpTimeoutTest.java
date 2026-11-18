package com.fintech.resilience;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;

import java.net.InetSocketAddress;
import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The most common production outage: no client timeout, so one slow dependency pins every thread. */
class HttpTimeoutTest {

    static HttpServer server;
    static int port;

    @BeforeAll
    static void slowServer() throws Exception {
        server = HttpServer.create(new InetSocketAddress(0), 0);
        server.createContext("/slow", ex -> {
            try { Thread.sleep(3_000); } catch (InterruptedException ignored) { }
            byte[] body = "late".getBytes();
            ex.sendResponseHeaders(200, body.length);
            ex.getResponseBody().write(body);
            ex.close();
        });
        server.createContext("/fast", ex -> {
            byte[] body = "ok".getBytes();
            ex.sendResponseHeaders(200, body.length);
            ex.getResponseBody().write(body);
            ex.close();
        });
        server.start();
        port = server.getAddress().getPort();
    }

    @AfterAll
    static void stop() { server.stop(0); }

    @Test
    void readTimeoutFailsFastInsteadOfHangingForTheServer() {
        var factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofMillis(500));
        factory.setReadTimeout(Duration.ofMillis(300));            // budget for the PSP call, derived from the caller's SLO
        RestClient client = RestClient.builder().requestFactory(factory).baseUrl("http://localhost:" + port).build();

        assertThat(client.get().uri("/fast").retrieve().body(String.class)).isEqualTo("ok");

        long start = System.nanoTime();
        assertThatThrownBy(() -> client.get().uri("/slow").retrieve().body(String.class)).isInstanceOf(ResourceAccessException.class);
        assertThat((System.nanoTime() - start) / 1_000_000).isBetween(250L, 1_500L);
    }

    @Test
    void connectTimeoutAgainstBlackholedAddress() {
        var factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofMillis(300));
        RestClient client = RestClient.builder().requestFactory(factory).build();
        long start = System.nanoTime();
        // 10.255.255.1 is a non-routable address: SYN never answered -> connect timeout (not the OS default of ~2 min)
        assertThatThrownBy(() -> client.get().uri("http://10.255.255.1:81/x").retrieve().body(String.class)).isInstanceOf(ResourceAccessException.class);
        assertThat((System.nanoTime() - start) / 1_000_000).isLessThan(5_000);
    }
}
