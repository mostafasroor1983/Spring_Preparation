package com.fintech.security.p01_jwt;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/**
 * @param secret  Base64 HMAC key (>= 256 bit). Supplied via env var FINTECH_JWT_SECRET; never committed.
 *                When empty, an ephemeral key is generated at startup (dev only; tokens die with the JVM).
 * @param ttl     access token lifetime. Keep it short (5-15 min) and pair with refresh tokens / re-auth.
 * @param issuer  value of the {@code iss} claim; verified on parse.
 */
@ConfigurationProperties(prefix = "fintech.jwt")
public record JwtProperties(String secret, Duration ttl, String issuer) {
    public JwtProperties {
        if (ttl == null) ttl = Duration.ofMinutes(15);
        if (issuer == null) issuer = "fintech-auth";
    }
}
