package com.fintech.microservices.p02_payments.p05_strangler;

import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.util.zip.CRC32;

/**
 * Strangler fig: put a facade in front of the legacy system and move functionality piece by piece.
 * Routing is sticky per customer (hash, not random) so one customer never flips between systems mid-session.
 */
@Component
public class StranglerRouter {

    public enum Target { LEGACY, MODERN }

    private final StranglerProperties props;

    public StranglerRouter(StranglerProperties props) { this.props = props; }

    public Target route(String operation, String customerId) {
        if (props.fullyMigrated().contains(operation)) return Target.MODERN;
        int percent = props.rolloutPercent().getOrDefault(operation, 0);
        return bucket(customerId) < percent ? Target.MODERN : Target.LEGACY;
    }

    static int bucket(String customerId) {
        CRC32 crc = new CRC32();
        crc.update(customerId.getBytes(StandardCharsets.UTF_8));
        return (int) (crc.getValue() % 100);
    }
}
