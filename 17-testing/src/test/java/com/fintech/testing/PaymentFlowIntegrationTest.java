package com.fintech.testing;

import com.fintech.testing.p01_domain.Payment;
import com.fintech.testing.p02_persistence.PaymentRepository;
import com.fintech.testing.p03_client.PspClient;
import com.fintech.testing.p04_service.PaymentService;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.boot.test.mock.mockito.SpyBean;
import org.springframework.dao.DataAccessResourceFailureException;

import java.math.BigDecimal;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

/** Layer 3: full context on H2 with the external PSP mocked and the repository spied for fault injection. */
@SpringBootTest
class PaymentFlowIntegrationTest {

    @Autowired PaymentService service;
    @SpyBean PaymentRepository repo;
    @MockBean PspClient psp;

    @BeforeEach
    void approveByDefault() {
        reset(repo);
        when(psp.authorize(anyString(), any(), anyString())).thenReturn(PspClient.Outcome.AUTHORIZED);
    }

    @Test
    void endToEndThroughRealTransactionAndDatabase() {
        String key = UUID.randomUUID().toString();
        var first = service.pay(new PaymentService.Command(key, "carol", new BigDecimal("25.00"), "GBP"));
        var replay = service.pay(new PaymentService.Command(key, "carol", new BigDecimal("25.00"), "GBP"));
        assertThat(first.status()).isEqualTo(Payment.Status.ACCEPTED);
        assertThat(replay.paymentId()).isEqualTo(first.paymentId());
        verify(psp, times(1)).authorize(anyString(), any(), anyString());     // replay did not re-charge
    }

    @Test
    void failureInjection_databaseFailureOnSavePropagatesAndLeavesNoRow() {
        String key = UUID.randomUUID().toString();
        doThrow(new DataAccessResourceFailureException("connection reset")).when(repo).save(any());
        assertThatThrownBy(() -> service.pay(new PaymentService.Command(key, "dave", BigDecimal.TEN, "GBP")))
                .isInstanceOf(DataAccessResourceFailureException.class);
        reset(repo);
        assertThat(repo.findByIdempotencyKey(key)).isEmpty();
        // Note the real-world gap this exposes: the PSP authorized but we did not record it -> reconciliation
        // with the PSP report (module 19) or the outbox pattern (module 10) closes it.
        verify(psp).authorize(anyString(), any(), anyString());
    }
}
