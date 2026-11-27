package com.fintech.microservices.p03_sidecar;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.net.ConnectException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * A minimal sidecar/ambassador: the app talks plain HTTP to localhost; the sidecar adds cross-cutting behaviour
 * (correlation id, timeout, retry of idempotent requests, error mapping) before forwarding upstream.
 * In production this is Envoy/Istio/Linkerd, which also does mTLS, metrics and traffic shifting, language-agnostic.
 */
public class SidecarProxy implements AutoCloseable {

    private static final Set<String> HOP_BY_HOP = Set.of("connection", "keep-alive", "transfer-encoding", "host", "content-length", "upgrade");

    private final URI upstream;
    private final Duration timeout;
    private final int retries;
    private final HttpClient client;
    private final AtomicInteger upstreamAttempts = new AtomicInteger();
    private HttpServer server;

    public SidecarProxy(URI upstream, Duration timeout, int retries) {
        this.upstream = upstream;
        this.timeout = timeout;
        this.retries = retries;
        this.client = HttpClient.newBuilder().connectTimeout(timeout).build();
    }

    public int start() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.setExecutor(Executors.newCachedThreadPool());
        server.createContext("/", this::handle);
        server.start();
        return server.getAddress().getPort();
    }

    private void handle(HttpExchange ex) throws IOException {
        String correlationId = ex.getRequestHeaders().getFirst("X-Correlation-Id");
        if (correlationId == null) correlationId = UUID.randomUUID().toString();
        byte[] body = ex.getRequestBody().readAllBytes();
        String method = ex.getRequestMethod();
        boolean idempotent = method.equals("GET") || method.equals("HEAD") || method.equals("PUT") || method.equals("DELETE");

        HttpRequest.Builder rb = HttpRequest.newBuilder(upstream.resolve(ex.getRequestURI().toString()))
                .timeout(timeout)
                .method(method, body.length == 0 ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofByteArray(body));
        ex.getRequestHeaders().forEach((k, vs) -> { if (!HOP_BY_HOP.contains(k.toLowerCase())) vs.forEach(v -> rb.header(k, v)); });
        if (ex.getRequestHeaders().getFirst("X-Correlation-Id") == null) rb.header("X-Correlation-Id", correlationId);
        rb.header("X-Sidecar", "true");
        HttpRequest request = rb.build();

        int attempts = idempotent ? retries + 1 : 1;
        for (int attempt = 1; ; attempt++) {
            try {
                upstreamAttempts.incrementAndGet();
                HttpResponse<byte[]> resp = client.send(request, HttpResponse.BodyHandlers.ofByteArray());
                resp.headers().map().forEach((k, vs) -> { if (!HOP_BY_HOP.contains(k.toLowerCase()) && !k.startsWith(":")) ex.getResponseHeaders().put(k, List.copyOf(vs)); });
                ex.getResponseHeaders().set("X-Correlation-Id", correlationId);
                reply(ex, resp.statusCode(), resp.body());
                return;
            } catch (HttpTimeoutException te) {
                reply(ex, 504, "upstream timeout".getBytes());                    // never retry a timeout blindly
                return;
            } catch (ConnectException ce) {
                if (attempt >= attempts) { reply(ex, 502, "upstream unreachable".getBytes()); return; }
            } catch (InterruptedException ie) {
                Thread.currentThread().interrupt();
                reply(ex, 503, "interrupted".getBytes());
                return;
            }
        }
    }

    private static void reply(HttpExchange ex, int status, byte[] body) throws IOException {
        ex.sendResponseHeaders(status, body.length == 0 ? -1 : body.length);
        if (body.length > 0) ex.getResponseBody().write(body);
        ex.close();
    }

    public int upstreamAttempts() { return upstreamAttempts.get(); }

    @Override
    public void close() {
        if (server != null) server.stop(0);
    }
}
