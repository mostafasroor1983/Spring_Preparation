package com.fintech.boot.p01_config;

import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

import java.util.Arrays;
import java.util.List;

/** Tiny wrapper that makes "which profile am I running in?" testable without touching static state. */
@Component
public class EnvironmentInfo {

    private final Environment environment;

    public EnvironmentInfo(Environment environment) {
        this.environment = environment;
    }

    public List<String> activeProfiles() {
        return Arrays.asList(environment.getActiveProfiles());
    }

    public boolean isProduction() {
        return environment.matchesProfiles("prod");
    }

    public String region() {
        return environment.getProperty("fintech.region", "unknown");
    }
}
