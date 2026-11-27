package com.fintech.platform.p01_health;

import org.springframework.boot.actuate.health.Health;
import org.springframework.boot.actuate.health.HealthIndicator;
import org.springframework.stereotype.Component;

/**
 * Included in the READINESS group only (application.yml). If the PSP is down, the pod stops receiving traffic
 * but is NOT restarted: restarting cannot fix a downstream outage and would cause a restart storm across all pods.
 */
@Component("psp")
public class PspHealthIndicator implements HealthIndicator {
    private final PspConnectivity psp;

    public PspHealthIndicator(PspConnectivity psp) { this.psp = psp; }

    @Override
    public Health health() {
        return psp.isUp() ? Health.up().build() : Health.outOfService().withDetail("reason", "PSP unreachable").build();
    }
}
