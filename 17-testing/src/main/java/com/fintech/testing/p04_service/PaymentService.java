package com.fintech.testing.p04_service;

import com.fintech.testing.p01_domain.FeeCalculator;
import com.fintech.testing.p01_domain.Payment;
import com.fintech.testing.p02_persistence.PaymentRepository;
import com.fintech.testing.p03_client.PspClient;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.*;
import java.util.UUID;

@Service
public class PaymentService {

    public record Command(String idempotencyKey, String debtor, BigDecimal amount, String currency) {}
    public record Receipt(String paymentId, Payment.Status status, BigDecimal fee, LocalDate settlementDate) {}

    static final BigDecimal DAILY_LIMIT = new BigDecimal("10000.00");
    private static final ZoneId LONDON = ZoneId.of("Europe/London");

    private final PaymentRepository repo;
    private final PspClient psp;
    private final Clock clock;
    private final LocalTime cutoff;

    public PaymentService(PaymentRepository repo, PspClient psp, Clock clock, @Value("${fintech.cutoff:16:00}") LocalTime cutoff) {
        this.repo = repo;
        this.psp = psp;
        this.clock = clock;
        this.cutoff = cutoff;
    }

    @Transactional
    public Receipt pay(Command cmd) {
        var existing = repo.findByIdempotencyKey(cmd.idempotencyKey());
        if (existing.isPresent()) return receipt(existing.get());

        Instant now = Instant.now(clock);
        Instant startOfDay = now.atZone(LONDON).toLocalDate().atStartOfDay(LONDON).toInstant();
        BigDecimal fee = FeeCalculator.fee(cmd.amount());
        String id = UUID.randomUUID().toString();

        Payment.Status status;
        if (repo.totalSince(cmd.debtor(), startOfDay).add(cmd.amount()).compareTo(DAILY_LIMIT) > 0) {
            status = Payment.Status.REJECTED;
        } else {
            status = switch (psp.authorize(id, cmd.amount(), cmd.currency())) {
                case AUTHORIZED -> Payment.Status.ACCEPTED;
                case DECLINED -> Payment.Status.REJECTED;
                case UNAVAILABLE -> Payment.Status.PENDING;      // retried later by a job; never "approve on failure"
            };
        }
        return receipt(repo.save(new Payment(id, cmd.idempotencyKey(), cmd.debtor(), cmd.amount(), fee, cmd.currency(), status, now)));
    }

    /** Before the cut-off: same business day; after it or on weekends: next business day. */
    LocalDate settlementDate(Instant createdAt) {
        ZonedDateTime t = createdAt.atZone(LONDON);
        LocalDate d = t.toLocalTime().isBefore(cutoff) ? t.toLocalDate() : t.toLocalDate().plusDays(1);
        while (d.getDayOfWeek() == DayOfWeek.SATURDAY || d.getDayOfWeek() == DayOfWeek.SUNDAY) d = d.plusDays(1);
        return d;
    }

    private Receipt receipt(Payment p) {
        return new Receipt(p.getId(), p.getStatus(), p.getFee(), settlementDate(p.getCreatedAt()));
    }
}
