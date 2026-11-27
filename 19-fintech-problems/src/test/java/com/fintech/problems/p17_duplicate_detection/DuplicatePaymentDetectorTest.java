package com.fintech.problems.p17_duplicate_detection;

import com.fintech.problems.p17_duplicate_detection.DuplicatePaymentDetector.Payment;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;

import static com.fintech.problems.p17_duplicate_detection.DuplicatePaymentDetector.Verdict.*;
import static org.assertj.core.api.Assertions.assertThat;

class DuplicatePaymentDetectorTest {

    final Instant t = Instant.parse("2025-02-01T10:00:00Z");
    final DuplicatePaymentDetector d = new DuplicatePaymentDetector(Duration.ofMinutes(30));

    Payment pay(String ref, String amount, int minutesLater) {
        return new Payment("acme", "supplier-9", new BigDecimal(amount), ref, t.plus(Duration.ofMinutes(minutesLater)));
    }

    @Test
    void sameReferenceInsideWindowIsDuplicateEvenIfFormattedDifferently() {
        assertThat(d.check(pay("INV-2025-001", "1500.00", 0))).isEqualTo(UNIQUE);
        assertThat(d.check(pay("inv 2025/001", "1500.0", 5))).isEqualTo(DUPLICATE);
    }

    @Test
    void sameAmountDifferentReferenceIsOnlySuspected() {
        assertThat(d.check(pay("INV-1", "99.00", 0))).isEqualTo(UNIQUE);
        assertThat(d.check(pay("INV-2", "99.00", 1))).isEqualTo(SUSPECTED);   // could be two genuine invoices
        assertThat(d.check(pay(null, "99.00", 2))).isEqualTo(SUSPECTED);
    }

    @Test
    void outsideWindowOrDifferentAmountIsUnique() {
        assertThat(d.check(pay("INV-7", "10.00", 0))).isEqualTo(UNIQUE);
        assertThat(d.check(pay("INV-7", "10.00", 31))).isEqualTo(UNIQUE);    // monthly rent is not a duplicate
        assertThat(d.check(pay("INV-7", "10.01", 32))).isEqualTo(UNIQUE);
    }
}
