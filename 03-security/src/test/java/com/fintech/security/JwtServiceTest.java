package com.fintech.security;

import com.fintech.security.p01_jwt.JwtProperties;
import com.fintech.security.p01_jwt.JwtService;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.ExpiredJwtException;
import io.jsonwebtoken.IncorrectClaimException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.SignatureException;
import org.junit.jupiter.api.Test;

import javax.crypto.SecretKey;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class JwtServiceTest {

    private final SecretKey key = Jwts.SIG.HS256.key().build();
    private final Instant t0 = Instant.parse("2025-01-01T10:00:00Z");
    private final JwtProperties props = new JwtProperties(null, Duration.ofMinutes(5), "fintech-auth");

    private JwtService serviceAt(Instant now) {
        return new JwtService(key, props, Clock.fixed(now, ZoneOffset.UTC));
    }

    @Test
    void roundTripCarriesSubjectRolesAndIssuer() {
        JwtService svc = serviceAt(t0);
        String token = svc.issue("teller", List.of("TELLER"));
        Claims claims = svc.verify(token);
        assertThat(claims.getSubject()).isEqualTo("teller");
        assertThat(claims.getIssuer()).isEqualTo("fintech-auth");
        assertThat(claims.getId()).isNotBlank();
        assertThat(svc.roles(claims)).containsExactly("TELLER");
        assertThat(claims.getExpiration().toInstant()).isEqualTo(t0.plus(Duration.ofMinutes(5)));
    }

    @Test
    void expiredTokenIsRejectedBeyondClockSkew() {
        String token = serviceAt(t0).issue("teller", List.of());
        assertThatThrownBy(() -> serviceAt(t0.plus(Duration.ofMinutes(6))).verify(token))
                .isInstanceOf(ExpiredJwtException.class);
        // 20 seconds past expiry is inside the 30s skew window
        assertThat(serviceAt(t0.plus(Duration.ofMinutes(5).plusSeconds(20))).verify(token).getSubject()).isEqualTo("teller");
    }

    @Test
    void tamperedPayloadFailsSignature() {
        String token = serviceAt(t0).issue("teller", List.of("TELLER"));
        String[] parts = token.split("\\.");
        String forgedPayload = java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(
                new String(java.util.Base64.getUrlDecoder().decode(parts[1])).replace("TELLER", "ADMIN").getBytes());
        String forged = parts[0] + "." + forgedPayload + "." + parts[2];
        assertThatThrownBy(() -> serviceAt(t0).verify(forged)).isInstanceOf(SignatureException.class);
    }

    @Test
    void tokenFromAnotherKeyIsRejected() {
        String token = new JwtService(Jwts.SIG.HS256.key().build(), props, Clock.fixed(t0, ZoneOffset.UTC)).issue("x", List.of());
        assertThatThrownBy(() -> serviceAt(t0).verify(token)).isInstanceOf(SignatureException.class);
    }

    @Test
    void wrongIssuerIsRejected() {
        JwtService other = new JwtService(key, new JwtProperties(null, Duration.ofMinutes(5), "evil"), Clock.fixed(t0, ZoneOffset.UTC));
        assertThatThrownBy(() -> serviceAt(t0).verify(other.issue("x", List.of()))).isInstanceOf(IncorrectClaimException.class);
    }
}
