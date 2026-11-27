package com.fintech.platform.p02_shutdown;

import com.fintech.platform.PlatformApplication;

import org.junit.jupiter.api.Test;
import org.springframework.boot.SpringApplication;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.web.client.RestClient;

import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * SIGTERM in Kubernetes = context close. With server.shutdown=graceful the in-flight settlement completes
 * instead of being cut off (which would leave the client not knowing whether money moved).
 */
class GracefulShutdownTest {

    @Test
    @SuppressWarnings("unchecked")
    void inFlightRequestCompletesDuringShutdown() throws Exception {
        ConfigurableApplicationContext ctx = SpringApplication.run(PlatformApplication.class, "--server.port=0", "--management.server.port=0");
        int port = Integer.parseInt(ctx.getEnvironment().getProperty("local.server.port"));
        RestClient client = RestClient.create("http://localhost:" + port);

        CompletableFuture<Map<String, String>> inFlight = CompletableFuture.supplyAsync(() ->
                client.get().uri("/api/payments/settle?workMs=1500").retrieve().body(Map.class));
        PaymentController controller = ctx.getBean(PaymentController.class);
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (controller.inFlight() == 0) {        // was Thread.sleep(300): flaky if the request arrived late
            assertThat(System.nanoTime()).as("request never reached the controller").isLessThan(deadline);
            Thread.onSpinWait();
        }
        long start = System.nanoTime();
        ctx.close();                               // what SIGTERM triggers
        long shutdownMs = (System.nanoTime() - start) / 1_000_000;

        assertThat(inFlight.get(5, TimeUnit.SECONDS)).containsEntry("status", "SETTLED");
        assertThat(shutdownMs).isGreaterThanOrEqualTo(800);   // shutdown waited for the in-flight request
        assertThat(ctx.isActive()).isFalse();
    }
}
