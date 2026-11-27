package com.fintech.platform.p01_health;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.availability.AvailabilityChangeEvent;
import org.springframework.boot.availability.LivenessState;
import org.springframework.boot.availability.ReadinessState;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalManagementPort;
import org.springframework.context.ApplicationContext;
import org.springframework.web.client.HttpStatusCodeException;
import org.springframework.web.client.RestClient;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = "management.server.port=0")
class ProbesTest {

    @LocalManagementPort int managementPort;
    @Autowired PspConnectivity psp;
    @Autowired ApplicationContext ctx;

    @AfterEach
    void restore() {
        psp.set(true);
        AvailabilityChangeEvent.publish(ctx, ReadinessState.ACCEPTING_TRAFFIC);
        AvailabilityChangeEvent.publish(ctx, LivenessState.CORRECT);
    }

    private int status(String path) {
        try {
            return RestClient.create("http://localhost:" + managementPort).get().uri(path).retrieve().toBodilessEntity().getStatusCode().value();
        } catch (HttpStatusCodeException e) {
            return e.getStatusCode().value();
        }
    }

    @Test
    void healthyPodIsLiveAndReady() {
        assertThat(status("/actuator/health/liveness")).isEqualTo(200);
        assertThat(status("/actuator/health/readiness")).isEqualTo(200);
    }

    @Test
    void failureInjection_downstreamOutageMakesPodUnreadyButStillLive() {
        psp.set(false);
        assertThat(status("/actuator/health/readiness")).isEqualTo(503);   // removed from Service endpoints: no traffic
        assertThat(status("/actuator/health/liveness")).isEqualTo(200);    // NOT restarted: a restart cannot fix the PSP
    }

    @Test
    void appCanTakeItselfOutOfRotationOrDeclareItselfBroken() {
        AvailabilityChangeEvent.publish(ctx, ReadinessState.REFUSING_TRAFFIC);  // e.g. warming caches, draining a queue
        assertThat(status("/actuator/health/readiness")).isEqualTo(503);
        assertThat(status("/actuator/health/liveness")).isEqualTo(200);

        AvailabilityChangeEvent.publish(ctx, LivenessState.BROKEN);              // e.g. unrecoverable internal state
        assertThat(status("/actuator/health/liveness")).isEqualTo(503);          // kubelet will restart the container
    }
}
