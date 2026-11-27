package com.fintech.microservices.p02_payments.p05_strangler;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.Map;
import java.util.Set;

/**
 * Migration plan as configuration, so ops can move traffic without a deploy:
 * {@code fully-migrated} operations always go to the new service; {@code rollout-percent} sends a sticky
 * percentage of customers; everything else stays on the legacy system.
 */
@ConfigurationProperties(prefix = "fintech.strangler")
public record StranglerProperties(Set<String> fullyMigrated, Map<String, Integer> rolloutPercent) {
    public StranglerProperties {
        if (fullyMigrated == null) fullyMigrated = Set.of();
        if (rolloutPercent == null) rolloutPercent = Map.of();
    }
}
