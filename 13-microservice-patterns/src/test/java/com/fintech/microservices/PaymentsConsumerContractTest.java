package com.fintech.microservices;

import com.fintech.microservices.p02_payments.PaymentsApplication;
import com.fintech.microservices.p02_payments.p02_client.AccountNotFoundException;
import com.fintech.microservices.p02_payments.p02_client.LedgerClient;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.context.ConfigurableApplicationContext;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Consumer side: a stub generated from the contracts stands in for ledger-service; no real provider needed. */
class PaymentsConsumerContractTest {

    static HttpServer stub;
    static ConfigurableApplicationContext payments;

    @BeforeAll
    static void start() throws Exception {
        stub = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        for (Contracts.Contract c : Contracts.load("ledger")) {
            stub.createContext(c.path(), ex -> {
                byte[] body = c.body().toString().getBytes(StandardCharsets.UTF_8);
                ex.getResponseHeaders().set("Content-Type", c.contentType());
                ex.sendResponseHeaders(c.status(), body.length);
                ex.getResponseBody().write(body);
                ex.close();
            });
        }
        stub.start();
        payments = Apps.start(PaymentsApplication.class, "payments", Map.of(
                "spring.cloud.discovery.client.simple.instances.ledger-service[0].uri", "http://127.0.0.1:" + stub.getAddress().getPort()));
    }

    @AfterAll
    static void stop() {
        payments.close();
        stub.stop(0);
    }

    @Test
    void feignClientUnderstandsTheContractedResponses() {
        LedgerClient client = payments.getBean(LedgerClient.class);
        LedgerClient.AccountDto a = client.account("ACC-1");
        assertThat(a.accountId()).isEqualTo("ACC-1");
        assertThat(a.currency()).isEqualTo("EUR");
        assertThat(a.balance()).isEqualByComparingTo("125.50");
        assertThatThrownBy(() -> client.account("ACC-404")).isInstanceOf(AccountNotFoundException.class);
    }
}
