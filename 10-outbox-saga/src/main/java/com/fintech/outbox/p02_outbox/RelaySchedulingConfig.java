package com.fintech.outbox.p02_outbox;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/** Scheduling is only switched on when the relay is enabled (off in tests, which call relayOnce() directly). */
@Configuration
@EnableScheduling
@ConditionalOnProperty(prefix = "fintech.outbox.relay", name = "enabled", havingValue = "true")
public class RelaySchedulingConfig {
}
