package com.fintech.testing.p04_service;

import com.fintech.testing.p01_domain.Payment;

import com.fintech.testing.p02_persistence.PaymentRepository;
import com.fintech.testing.p03_client.PspClient;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.*;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Layer 1b: service logic with Mockito. Collaborators are mocked; time is a fixed Clock (deterministic cut-offs). */
@ExtendWith(MockitoExtension.class)
class PaymentServiceUnitTest {

    @Mock PaymentRepository repo;
    @Mock PspClient psp;
    PaymentService service;

    static Clock at(String isoInstant) { return Clock.fixed(Instant.parse(isoInstant), ZoneOffset.UTC); }

    @BeforeEach
    void setup() {
        service = new PaymentService(repo, psp, at("2025-03-12T10:00:00Z"), LocalTime.of(16, 0)); // Wednesday
        lenient().when(repo.save(any())).thenAnswer(inv -> inv.getArgument(0));
        lenient().when(repo.totalSince(anyString(), any())).thenReturn(BigDecimal.ZERO);
    }

    @Test
    void authorizedPaymentIsAcceptedWithFeeAndSameDaySettlement() {
        when(psp.authorize(anyString(), any(), eq("GBP"))).thenReturn(PspClient.Outcome.AUTHORIZED);
        var r = service.pay(new PaymentService.Command("k1", "alice", new BigDecimal("1000.00"), "GBP"));
        assertThat(r.status()).isEqualTo(Payment.Status.ACCEPTED);
        assertThat(r.fee()).isEqualByComparingTo("3.10");
        assertThat(r.settlementDate()).isEqualTo(LocalDate.of(2025, 3, 12));

        ArgumentCaptor<Payment> saved = ArgumentCaptor.forClass(Payment.class);
        verify(repo).save(saved.capture());
        assertThat(saved.getValue().getAmount()).isEqualByComparingTo("1000.00");
    }

    @Test
    void failureInjection_pspOutageYieldsPendingNeverAccepted() {
        when(psp.authorize(anyString(), any(), anyString())).thenReturn(PspClient.Outcome.UNAVAILABLE);
        var r = service.pay(new PaymentService.Command("k2", "alice", BigDecimal.TEN, "GBP"));
        assertThat(r.status()).isEqualTo(Payment.Status.PENDING);
    }

    @Test
    void dailyLimitRejectsWithoutCallingThePsp() {
        when(repo.totalSince(eq("bob"), any())).thenReturn(new BigDecimal("9999.99"));
        var r = service.pay(new PaymentService.Command("k3", "bob", new BigDecimal("0.02"), "GBP"));
        assertThat(r.status()).isEqualTo(Payment.Status.REJECTED);
        verifyNoInteractions(psp);                                         // no external call, no cost, no side effect
    }

    @Test
    void idempotentReplayReturnsStoredPaymentAndDoesNothingElse() {
        Payment stored = new Payment("p-1", "k4", "alice", BigDecimal.TEN, new BigDecimal("0.50"), "GBP", Payment.Status.ACCEPTED, Instant.parse("2025-03-12T09:00:00Z"));
        when(repo.findByIdempotencyKey("k4")).thenReturn(Optional.of(stored));
        var r = service.pay(new PaymentService.Command("k4", "alice", BigDecimal.TEN, "GBP"));
        assertThat(r.paymentId()).isEqualTo("p-1");
        verify(repo, never()).save(any());
        verifyNoInteractions(psp);
    }

    @Test
    void cutOffAndWeekendRollingUseTheInjectedClockAndLondonTime() {
        assertThat(service.settlementDate(Instant.parse("2025-03-12T15:59:59Z"))).isEqualTo(LocalDate.of(2025, 3, 12));
        assertThat(service.settlementDate(Instant.parse("2025-03-12T16:00:00Z"))).isEqualTo(LocalDate.of(2025, 3, 13));
        assertThat(service.settlementDate(Instant.parse("2025-03-14T17:00:00Z"))).isEqualTo(LocalDate.of(2025, 3, 17)); // Fri late -> Mon
        // BST: 15:30 UTC on 2 July is 16:30 in London => after the cut-off
        assertThat(service.settlementDate(Instant.parse("2025-07-02T15:30:00Z"))).isEqualTo(LocalDate.of(2025, 7, 3));
    }
}
