package com.fintech.security.p01_jwt;

import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.io.Decoders;
import io.jsonwebtoken.security.Keys;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import javax.crypto.SecretKey;

@Configuration
public class JwtKeyConfig {

    private static final Logger log = LoggerFactory.getLogger(JwtKeyConfig.class);

    @Bean
    public SecretKey jwtSigningKey(JwtProperties props) {
        if (props.secret() == null || props.secret().isBlank()) {
            log.warn("No fintech.jwt.secret configured: generating an EPHEMERAL HS256 key. Do not do this in production.");
            return Jwts.SIG.HS256.key().build();
        }
        return Keys.hmacShaKeyFor(Decoders.BASE64.decode(props.secret()));
    }
}
