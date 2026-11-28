package com.fintech.microservices;

import com.fintech.eurekatest.EurekaJersey3ClientConfig;
import com.fintech.eurekatest.EurekaServerTestApp;
import com.fintech.microservices.p01_ledger.LedgerServiceApplication;
import com.fintech.microservices.p02_payments.PaymentsApplication;
import com.fintech.microservices.p02_payments.p02_client.LedgerClient;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.cloud.client.discovery.DiscoveryClient;
import org.springframework.context.ConfigurableApplicationContext;

import java.time.Duration;
import java.util.HashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/** Registry -> provider registers itself -> consumer discovers it -> Feign + LoadBalancer call by logical name. */
class EurekaDiscoveryTest {

    static ConfigurableApplicationContext eureka, ledger, payments;

    static Map<String, String> eurekaClient(String zone) {
        Map<String, String> m = new HashMap<>();
        m.put("eureka.client.enabled", "true");
        m.put("eureka.client.service-url.defaultZone", zone);
        m.put("eureka.client.registry-fetch-interval-seconds", "1");
        m.put("eureka.client.initial-instance-info-replication-interval-seconds", "1");
        m.put("eureka.client.instance-info-replication-interval-seconds", "1");
        m.put("eureka.instance.lease-renewal-interval-in-seconds", "1");
        m.put("eureka.instance.hostname", "localhost");
        m.put("eureka.instance.prefer-ip-address", "false");
        return m;
    }

    @BeforeAll
    static void start() {
        eureka = Apps.start(EurekaServerTestApp.class, null, Map.of(
                "spring.application.name", "eureka",
                "eureka.client.enabled", "true",
                "eureka.client.register-with-eureka", "false",
                "eureka.client.fetch-registry", "false",
                // Standalone server: with hostname=localhost the default peer URL (localhost:8761) is recognised as
                // "this node" and dropped, instead of being retried as a replication peer that does not exist.
                "eureka.instance.hostname", "localhost",
                "eureka.server.enable-self-preservation", "false",
                "eureka.server.response-cache-update-interval-ms", "500",
                "eureka.server.use-read-only-response-cache", "false"));
        String zone = "http://localhost:" + Apps.port(eureka) + "/eureka/";
        // EurekaJersey3ClientConfig: see its Javadoc (server and clients share one test classpath).
        ledger = Apps.start(LedgerServiceApplication.class, "ledger", eurekaClient(zone), EurekaJersey3ClientConfig.class);
        payments = Apps.start(PaymentsApplication.class, "payments", eurekaClient(zone), EurekaJersey3ClientConfig.class);
    }

    @AfterAll
    static void stop() {
        if (payments != null) payments.close();
        if (ledger != null) ledger.close();
        if (eureka != null) eureka.close();
    }

    @Test
    void consumerFindsProviderThroughTheRegistryAndCallsItByName() {
        DiscoveryClient discovery = payments.getBean(DiscoveryClient.class);
        await().atMost(Duration.ofSeconds(60)).pollInterval(Duration.ofMillis(500)).untilAsserted(() ->
                assertThat(discovery.getInstances("ledger-service")).isNotEmpty());
        var instance = discovery.getInstances("ledger-service").get(0);
        assertThat(instance.getPort()).isEqualTo(Apps.port(ledger));

        LedgerClient client = payments.getBean(LedgerClient.class);
        await().atMost(Duration.ofSeconds(30)).ignoreExceptions().untilAsserted(() ->
                assertThat(client.account("ACC-1").balance()).isEqualByComparingTo("125.50"));
    }
}
