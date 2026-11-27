package com.fintech.microservices;

import com.fintech.configtest.ConfigServerTestApp;
import com.fintech.microservices.p02_payments.PaymentLimits;
import com.fintech.microservices.p02_payments.PaymentsApplication;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.web.client.RestClient;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class ConfigServerTest {

    static ConfigurableApplicationContext configServer;

    @BeforeAll
    static void start() {
        configServer = Apps.start(ConfigServerTestApp.class, null, Map.of(
                "spring.application.name", "config-server",
                "spring.profiles.active", "native",
                "spring.cloud.config.server.native.search-locations", "classpath:/config-repo/"));
    }

    @AfterAll
    static void stop() { configServer.close(); }

    @Test
    void serverExposesEnvironmentPerApplicationAndProfile() {
        String json = RestClient.create("http://localhost:" + Apps.port(configServer)).get()
                .uri("/payments-service/default").retrieve().body(String.class);
        assertThat(json).contains("\"name\":\"payments-service\"").contains("5000.00").contains("instant-payments");
    }

    @Test
    void clientImportsConfigurationAtStartupOverridingLocalDefaults() {
        String local;
        try (ConfigurableApplicationContext withoutServer = Apps.start(PaymentsApplication.class, "payments", Map.of())) {
            local = withoutServer.getBean(PaymentLimits.class).maxAmount().toPlainString();
        }
        assertThat(local).isEqualTo("1000.00");                                  // payments.yml default

        try (ConfigurableApplicationContext withServer = Apps.start(PaymentsApplication.class, "payments", Map.of(
                "spring.cloud.config.enabled", "true",
                "spring.config.import", "configserver:http://localhost:" + Apps.port(configServer)))) {
            assertThat(withServer.getBean(PaymentLimits.class).maxAmount()).isEqualByComparingTo("5000.00");
            assertThat(withServer.getEnvironment().getProperty("fintech.feature.instant-payments")).isEqualTo("true");
        }
    }
}
