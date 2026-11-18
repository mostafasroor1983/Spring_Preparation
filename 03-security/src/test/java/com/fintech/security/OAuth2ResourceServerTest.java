package com.fintech.security;

import io.jsonwebtoken.Jwts;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import javax.crypto.SecretKey;
import java.time.Instant;
import java.util.Date;
import java.util.List;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class OAuth2ResourceServerTest {

    @Autowired MockMvc mvc;
    @Autowired SecretKey key;

    /** A token as an external authorization server would mint it: scope claim, no custom roles. */
    private String externalToken(String scope) {
        return Jwts.builder().subject("svc-reporting").claim("scope", scope)
                .issuedAt(new Date()).expiration(Date.from(Instant.now().plusSeconds(300))).signWith(key).compact();
    }

    @Test
    void scopeIsRequired() throws Exception {
        mvc.perform(get("/oauth2-api/payments").header("Authorization", "Bearer " + externalToken("payments:read")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.subject").value("svc-reporting"))
                .andExpect(jsonPath("$.authorities[0]").value("SCOPE_payments:read"));
        mvc.perform(get("/oauth2-api/payments").header("Authorization", "Bearer " + externalToken("payments:write")))
                .andExpect(status().isForbidden());
    }

    @Test
    void noTokenIs401WithWwwAuthenticate() throws Exception {
        mvc.perform(get("/oauth2-api/me")).andExpect(status().isUnauthorized())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.header().string("WWW-Authenticate", "Bearer"));
    }

    @Test
    void jwtPostProcessorForFastTests() throws Exception {
        mvc.perform(get("/oauth2-api/payments").with(jwt().jwt(j -> j.subject("tester").claim("scope", "payments:read"))
                        .authorities(List.of(new org.springframework.security.core.authority.SimpleGrantedAuthority("SCOPE_payments:read")))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.subject").value("tester"));
    }
}
