package com.fintech.problems.p09_reconciliation;

import com.fintech.problems.p09_reconciliation.StatementReconciler.BankLine;
import com.fintech.problems.p09_reconciliation.StatementReconciler.LedgerEntry;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class StatementReconcilerTest {

    static LocalDate d(int day) { return LocalDate.of(2025, 3, day); }
    static BigDecimal m(String s) { return new BigDecimal(s); }

    @Test
    void exactFuzzyMismatchAndUnmatched() {
        List<LedgerEntry> ledger = List.of(
                new LedgerEntry("L1", "INV-001", m("100.00"), d(3)),
                new LedgerEntry("L2", "inv 002", m("250.00"), d(3)),      // reference formatting differs
                new LedgerEntry("L3", "INV-003", m("75.00"), d(4)),       // bank booked 74.50: fee deducted => break
                new LedgerEntry("L4", null, m("19.99"), d(5)),            // no reference: fuzzy
                new LedgerEntry("L5", null, m("42.00"), d(5)));           // never arrived
        List<BankLine> bank = List.of(
                new BankLine("B1", "INV-001", m("100.0"), d(4)),
                new BankLine("B2", "INV002", m("250.00"), d(4)),
                new BankLine("B3", "INV-003", m("74.50"), d(4)),
                new BankLine("B4", "", m("19.99"), d(9)),                 // 4 days off: outside tolerance
                new BankLine("B5", "", m("19.99"), d(6)),                 // 1 day off: best candidate
                new BankLine("B6", "UNKNOWN", m("5.00"), d(6)));          // bank charge we did not book

        var report = StatementReconciler.reconcile(ledger, bank, 2);
        assertThat(report.matched()).containsEntry("L1", "B1").containsEntry("L2", "B2").containsEntry("L4", "B5").hasSize(3);
        assertThat(report.amountMismatches()).singleElement().satisfies(mm -> {
            assertThat(mm.ledger().id()).isEqualTo("L3");
            assertThat(mm.bank().amount()).isEqualByComparingTo("74.50");
        });
        assertThat(report.unmatchedLedger()).extracting(LedgerEntry::id).containsExactly("L5");
        assertThat(report.unmatchedBank()).extracting(BankLine::id).containsExactly("B4", "B6");
    }

    @Test
    void oneBankLineCanNeverSatisfyTwoLedgerEntries() {
        var report = StatementReconciler.reconcile(
                List.of(new LedgerEntry("L1", null, m("10.00"), d(1)), new LedgerEntry("L2", null, m("10.00"), d(1))),
                List.of(new BankLine("B1", null, m("10.00"), d(1))), 3);
        assertThat(report.matched()).hasSize(1);
        assertThat(report.unmatchedLedger()).hasSize(1);
    }
}
