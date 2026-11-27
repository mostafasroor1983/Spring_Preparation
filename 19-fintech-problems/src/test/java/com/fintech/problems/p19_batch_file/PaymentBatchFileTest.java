package com.fintech.problems.p19_batch_file;

import com.fintech.problems.p19_batch_file.PaymentBatchFile.Batch;
import com.fintech.problems.p19_batch_file.PaymentBatchFile.Payment;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class PaymentBatchFileTest {

    final Batch batch = new Batch("PAYROLL-2025-03", LocalDate.of(2025, 3, 28), List.of(
            new Payment(1, "GB82WEST12345698765432", new BigDecimal("2500.00"), "Salary March"),
            new Payment(2, "DE89370400440532013000", new BigDecimal("3100.50"), "Salary March"),
            new Payment(3, "NL91ABNA0417164300", new BigDecimal("1999.99"), "Salary March")));

    @Test
    void roundTrip() {
        String file = PaymentBatchFile.write(batch);
        assertThat(file).endsWith("T|3|7600.49\n");
        var parsed = PaymentBatchFile.parse(file);
        assertThat(parsed.ok()).isTrue();
        assertThat(parsed.batch()).isEqualTo(batch);
    }

    @Test
    void failureInjection_tamperedAmountIsCaughtByControlTotal() {
        String file = PaymentBatchFile.write(batch).replace("|3100.50|", "|9100.50|");
        var parsed = PaymentBatchFile.parse(file);
        assertThat(parsed.ok()).isFalse();
        assertThat(parsed.batch()).isNull();                                       // nothing gets paid
        assertThat(parsed.errors()).containsExactly("line 5: trailer total 7600.49 != 13600.49");
    }

    @Test
    void failureInjection_droppedLineAndBadRecordsAreAllReportedWithLineNumbers() {
        String[] lines = PaymentBatchFile.write(batch).split("\n");
        String broken = String.join("\n", lines[0], lines[1], lines[3].replace("1999.99", "1,999.99"), "D|4|BAD|1.00|x", lines[4]) + "\n";
        var parsed = PaymentBatchFile.parse(broken);
        assertThat(parsed.errors()).contains(
                "line 3: sequence 3, expected 2",
                "line 3: bad amount '1,999.99'",
                "line 4: bad IBAN",
                "line 5: trailer count 3 != 2");
    }

    @Test
    void garbageIsRejected() {
        assertThat(PaymentBatchFile.parse("").errors()).containsExactly("line 1: file too short");
        assertThat(PaymentBatchFile.parse("X|1|2\nT|0|0.00\n").errors()).contains("line 1: bad header");
    }
}
