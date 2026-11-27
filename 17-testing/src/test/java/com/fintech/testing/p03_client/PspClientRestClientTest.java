package com.fintech.testing.p03_client;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.client.RestClientTest;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;

import java.io.IOException;
import java.math.BigDecimal;
import java.net.SocketTimeoutException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;

/** Layer 2c: outbound HTTP slice. MockRestServiceServer fakes the PSP, including faults.
 *  Gotcha: with RestTemplateBuilder.rootUri(...) the mock server sees the RELATIVE path. */
@RestClientTest(components = PspClient.class, properties = "fintech.psp.base-url=http://psp.test")
class PspClientRestClientTest {

    @Autowired PspClient client;
    @Autowired MockRestServiceServer psp;

    @Test
    void sendsTheRightRequestAndMapsApproval() {
        psp.expect(requestTo("/v1/authorizations"))
                .andExpect(method(org.springframework.http.HttpMethod.POST))
                .andExpect(jsonPath("$.amount").value(12.34))
                .andExpect(jsonPath("$.currency").value("EUR"))
                .andRespond(withSuccess("{\"decision\":\"APPROVED\"}", MediaType.APPLICATION_JSON));
        assertThat(client.authorize("p-1", new BigDecimal("12.34"), "EUR")).isEqualTo(PspClient.Outcome.AUTHORIZED);
        psp.verify();
    }

    @Test
    void failureInjection_eachPspFaultMapsToTheRightOutcome() {
        psp.expect(requestTo("/v1/authorizations")).andRespond(withStatus(HttpStatus.PAYMENT_REQUIRED));
        assertThat(client.authorize("p", BigDecimal.ONE, "EUR")).isEqualTo(PspClient.Outcome.DECLINED);
        psp.reset();

        psp.expect(requestTo("/v1/authorizations")).andRespond(withServiceUnavailable());
        assertThat(client.authorize("p", BigDecimal.ONE, "EUR")).isEqualTo(PspClient.Outcome.UNAVAILABLE);
        psp.reset();

        psp.expect(requestTo("/v1/authorizations")).andRespond(withTooManyRequests());
        assertThat(client.authorize("p", BigDecimal.ONE, "EUR")).isEqualTo(PspClient.Outcome.UNAVAILABLE);
        psp.reset();

        psp.expect(requestTo("/v1/authorizations")).andRespond(withException(new SocketTimeoutException("read timed out")));
        assertThat(client.authorize("p", BigDecimal.ONE, "EUR")).isEqualTo(PspClient.Outcome.UNAVAILABLE);
        psp.reset();

        psp.expect(requestTo("/v1/authorizations")).andRespond(withSuccess("{\"decision\":\"DECLINED\"}", MediaType.APPLICATION_JSON));
        assertThat(client.authorize("p", BigDecimal.ONE, "EUR")).isEqualTo(PspClient.Outcome.DECLINED);
    }
}
