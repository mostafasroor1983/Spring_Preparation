package com.fintech.testing.p03_client;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.web.client.RestTemplateBuilder;
import org.springframework.http.HttpStatusCode;
import org.springframework.stereotype.Component;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.client.RestTemplate;

import java.math.BigDecimal;
import java.time.Duration;

/** Outbound HTTP adapter. Tested with @RestClientTest + MockRestServiceServer (no network). */
@Component
public class PspClient {

    public enum Outcome { AUTHORIZED, DECLINED, UNAVAILABLE }
    public record AuthRequest(String paymentId, BigDecimal amount, String currency) {}
    public record AuthResponse(String decision) {}

    private final RestTemplate rest;

    public PspClient(RestTemplateBuilder builder, @Value("${fintech.psp.base-url}") String baseUrl) {
        this.rest = builder.rootUri(baseUrl).setConnectTimeout(Duration.ofMillis(500)).setReadTimeout(Duration.ofSeconds(2)).build();
    }

    public Outcome authorize(String paymentId, BigDecimal amount, String currency) {
        try {
            AuthResponse r = rest.postForObject("/v1/authorizations", new AuthRequest(paymentId, amount, currency), AuthResponse.class);
            return r != null && "APPROVED".equals(r.decision()) ? Outcome.AUTHORIZED : Outcome.DECLINED;
        } catch (RestClientResponseException e) {
            HttpStatusCode s = e.getStatusCode();
            if (s.value() == 402 || s.value() == 422) return Outcome.DECLINED;   // business refusal
            return Outcome.UNAVAILABLE;                                            // 5xx, 429...
        } catch (ResourceAccessException timeoutOrConnect) {
            return Outcome.UNAVAILABLE;
        }
    }
}
