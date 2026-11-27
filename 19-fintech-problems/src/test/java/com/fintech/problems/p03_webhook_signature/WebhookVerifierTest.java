package com.fintech.problems.p03_webhook_signature;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;

import static com.fintech.problems.p03_webhook_signature.WebhookVerifier.Result.*;
import static org.assertj.core.api.Assertions.assertThat;

class WebhookVerifierTest {

    final Instant now = Instant.parse("2025-05-01T12:00:00Z");
    final Clock clock = Clock.fixed(now, ZoneOffset.UTC);
    final byte[] secret = "whsec_test_only".getBytes(StandardCharsets.UTF_8);
    final WebhookVerifier v = new WebhookVerifier(secret, Duration.ofMinutes(5), clock, 10_000);
    final String payload = "{\"id\":\"evt_1\",\"type\":\"payment.succeeded\",\"amount\":\"10.00\"}";

    @Test
    void validSignatureIsAcceptedOnce() {
        String h = v.header(now.getEpochSecond(), payload);
        assertThat(v.verify("evt_1", payload, h)).isEqualTo(OK);
        assertThat(v.verify("evt_1", payload, h)).isEqualTo(REPLAY);
    }

    @Test
    void tamperedPayloadOrWrongSecretFails() {
        String h = v.header(now.getEpochSecond(), payload);
        assertThat(v.verify("evt_2", payload.replace("10.00", "1000.00"), h)).isEqualTo(BAD_SIGNATURE);
        WebhookVerifier attacker = new WebhookVerifier("guess".getBytes(), Duration.ofMinutes(5), clock, 10);
        assertThat(v.verify("evt_3", payload, attacker.header(now.getEpochSecond(), payload))).isEqualTo(BAD_SIGNATURE);
        // shifting the timestamp invalidates the signature because t is signed too
        assertThat(v.verify("evt_4", payload, h.replace("t=" + now.getEpochSecond(), "t=" + (now.getEpochSecond() + 1)))).isEqualTo(BAD_SIGNATURE);
    }

    @Test
    void oldCaptureIsStaleAndGarbageIsMalformed() {
        long old = now.minus(Duration.ofMinutes(6)).getEpochSecond();
        assertThat(v.verify("evt_5", payload, v.header(old, payload))).isEqualTo(STALE);
        assertThat(v.verify("evt_6", payload, "nonsense")).isEqualTo(MALFORMED);
        assertThat(v.verify("evt_7", payload, "t=1,v1=zz")).isEqualTo(MALFORMED);
    }
}
