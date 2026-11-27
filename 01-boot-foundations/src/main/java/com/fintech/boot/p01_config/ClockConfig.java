package com.fintech.boot.p01_config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;

import java.time.Clock;

/**
 * Inject a {@link Clock} everywhere instead of calling {@code Instant.now()} directly:
 * tests can then pin time and make expiry/cut-off logic deterministic.
 */
@Configuration
public class ClockConfig {

    @Bean
    @Profile("!test")
    public Clock systemClock() {
        return Clock.systemUTC();
    }
}
