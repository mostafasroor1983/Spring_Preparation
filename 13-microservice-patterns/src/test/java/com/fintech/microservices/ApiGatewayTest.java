package com.fintech.microservices;

import com.fintech.gatewaytest.GatewayTestApp;
import com.fintech.microservices.p01_ledger.LedgerServiceApplication;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.web.client.RestClient;

import java.net.InetSocketAddress;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

/** Spring Cloud Gateway (Server MVC). Run: mvn test -pl 13-microservice-patterns -Pgateway */
@Tag("gateway")
class ApiGatewayTest {

    static ConfigurableApplicationContext ledger, gateway;
    static HttpServer headerSpy;
    static final AtomicReference<String> seenHeader = new AtomicReference<>();

    @BeforeAll
    static void start() throws Exception {
        ledger = Apps.start(LedgerServiceApplication.class, "ledger", Map.of());
        headerSpy = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        headerSpy.createContext("/", ex -> {
            seenHeader.set(ex.getRequestHeaders().getFirst("X-Gateway") + "|" + ex.getRequestURI().getPath());
            ex.sendResponseHeaders(204, -1);
            ex.close();
        });
        headerSpy.start();

        Map<String, String> p = new HashMap<>();
        p.put("spring.cloud.gateway.mvc.routes[0].id", "ledger");
        p.put("spring.cloud.gateway.mvc.routes[0].uri", "http://localhost:" + Apps.port(ledger));
        p.put("spring.cloud.gateway.mvc.routes[0].predicates[0]", "Path=/ledger/**");
        p.put("spring.cloud.gateway.mvc.routes[0].filters[0]", "StripPrefix=1");
        p.put("spring.cloud.gateway.mvc.routes[1].id", "spy");
        p.put("spring.cloud.gateway.mvc.routes[1].uri", "http://127.0.0.1:" + headerSpy.getAddress().getPort());
        p.put("spring.cloud.gateway.mvc.routes[1].predicates[0]", "Path=/spy/**");
        p.put("spring.cloud.gateway.mvc.routes[1].filters[0]", "StripPrefix=1");
        p.put("spring.cloud.gateway.mvc.routes[1].filters[1]", "AddRequestHeader=X-Gateway, edge-1");
        gateway = Apps.start(GatewayTestApp.class, null, p);
    }

    @AfterAll
    static void stop() {
        gateway.close();
        ledger.close();
        headerSpy.stop(0);
    }

    @Test
    void routesByPathStripsPrefixAndAddsHeaders() {
        RestClient edge = RestClient.create("http://localhost:" + Apps.port(gateway));
        assertThat(edge.get().uri("/ledger/api/accounts/ACC-1").retrieve().body(String.class)).contains("\"balance\":\"125.50\"");
        edge.get().uri("/spy/anything").retrieve().toBodilessEntity();
        assertThat(seenHeader.get()).isEqualTo("edge-1|/anything");
    }
}
