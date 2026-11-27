package com.fintech.security.p01_jwt;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import org.springframework.stereotype.Service;

import javax.crypto.SecretKey;
import java.time.Clock;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.UUID;

/**
 * Issues and verifies HS256 JWTs with JJWT 0.12.
 *
 * <p>Interview point: HS256 (shared secret) is fine inside one trust boundary. Across services use RS256/ES256
 * so consumers only hold the public key (JWKS endpoint), and the issuer alone can mint tokens.</p>
 */
@Service
public class JwtService {

    private final SecretKey key;
    private final JwtProperties props;
    private final Clock clock;

    public JwtService(SecretKey key, JwtProperties props, Clock clock) {
        this.key = key;
        this.props = props;
        this.clock = clock;
    }

    public String issue(String subject, List<String> roles) {
        Instant now = Instant.now(clock);
        return Jwts.builder()
                .id(UUID.randomUUID().toString())          // jti: enables revocation lists
                .issuer(props.issuer())
                .subject(subject)
                .claim("roles", roles)
                .issuedAt(Date.from(now))
                .expiration(Date.from(now.plus(props.ttl())))
                .signWith(key)
                .compact();
    }

    /** @throws JwtException on bad signature, expiry, wrong issuer, malformed token. */
    public Claims verify(String token) {
        return Jwts.parser()
                .verifyWith(key)
                .requireIssuer(props.issuer())
                .clock(() -> Date.from(Instant.now(clock)))
                .clockSkewSeconds(30)
                .build()
                .parseSignedClaims(token)
                .getPayload();
    }

    @SuppressWarnings("unchecked")
    public List<String> roles(Claims claims) {
        Object roles = claims.get("roles");
        return roles instanceof List<?> list ? (List<String>) list : List.of();
    }

    /**
     * Authorities -> the {@code roles} claim (ROLE_ADMIN -> ADMIN). The inverse of what {@link JwtAuthenticationFilter}
     * does on the way in, so both directions of the mapping live in the token layer.
     */
    public static java.util.List<String> rolesOf(org.springframework.security.core.userdetails.UserDetails user) {
        return user.getAuthorities().stream().map(a -> a.getAuthority().replace("ROLE_", "")).toList();
    }
}
