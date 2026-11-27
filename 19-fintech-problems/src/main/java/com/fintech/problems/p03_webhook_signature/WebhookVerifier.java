package com.fintech.problems.p03_webhook_signature;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Duration;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * P03: verify a PSP webhook (Stripe-style header {@code t=<unix>,v1=<hex hmac>}).
 * Signature over "t.payload" with HMAC-SHA256, constant-time comparison, timestamp tolerance against replay of old
 * captures, and an event-id cache against replay within the tolerance window.
 */
public class WebhookVerifier {

    public enum Result { OK, BAD_SIGNATURE, STALE, REPLAY, MALFORMED }

    private final byte[] secret;
    private final Duration tolerance;
    private final Clock clock;
    private final Map<String, Long> seen;

    public WebhookVerifier(byte[] secret, Duration tolerance, Clock clock, int maxRemembered) {
        this.secret = secret.clone();
        this.tolerance = tolerance;
        this.clock = clock;
        this.seen = new LinkedHashMap<>(16, 0.75f, false) {
            @Override protected boolean removeEldestEntry(Map.Entry<String, Long> e) { return size() > maxRemembered; }
        };
    }

    public synchronized Result verify(String eventId, String payload, String header) {
        long t;
        String sig;
        try {
            Map<String, String> parts = new LinkedHashMap<>();
            for (String kv : header.split(",")) {
                String[] p = kv.split("=", 2);
                parts.put(p[0].trim(), p[1].trim());
            }
            t = Long.parseLong(parts.get("t"));
            sig = parts.get("v1");
            if (sig == null) return Result.MALFORMED;
        } catch (RuntimeException e) {
            return Result.MALFORMED;
        }
        byte[] expected = sign(t, payload);
        byte[] given;
        try {
            given = HexFormat.of().parseHex(sig);
        } catch (IllegalArgumentException e) {
            return Result.MALFORMED;
        }
        if (!MessageDigest.isEqual(expected, given)) return Result.BAD_SIGNATURE;         // constant time: no timing oracle
        if (Math.abs(clock.millis() / 1000 - t) > tolerance.toSeconds()) return Result.STALE;
        if (seen.putIfAbsent(eventId, t) != null) return Result.REPLAY;
        return Result.OK;
    }

    public byte[] sign(long unixSeconds, String payload) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret, "HmacSHA256"));
            return mac.doFinal((unixSeconds + "." + payload).getBytes(StandardCharsets.UTF_8));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    public String header(long unixSeconds, String payload) {
        return "t=" + unixSeconds + ",v1=" + HexFormat.of().formatHex(sign(unixSeconds, payload));
    }
}
