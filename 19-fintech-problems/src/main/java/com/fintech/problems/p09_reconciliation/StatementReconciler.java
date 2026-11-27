package com.fintech.problems.p09_reconciliation;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.*;

/**
 * P09: reconcile our ledger against the bank statement.
 * Pass 1: exact match on reference (and amount). Same reference but different amount => AMOUNT_MISMATCH (a break).
 * Pass 2: unreferenced lines matched on amount with a value-date tolerance, closest date first, one-to-one.
 * Everything left is an exception for operations. O(n log n) with hash maps instead of O(n^2) nested loops.
 */
public final class StatementReconciler {
    private StatementReconciler() {}

    public record LedgerEntry(String id, String reference, BigDecimal amount, LocalDate valueDate) {}
    public record BankLine(String id, String reference, BigDecimal amount, LocalDate valueDate) {}
    public record Mismatch(LedgerEntry ledger, BankLine bank) {}
    public record Report(Map<String, String> matched, List<Mismatch> amountMismatches, List<LedgerEntry> unmatchedLedger, List<BankLine> unmatchedBank) {}

    public static Report reconcile(List<LedgerEntry> ledger, List<BankLine> bank, int dateToleranceDays) {
        Map<String, String> matched = new LinkedHashMap<>();
        List<Mismatch> mismatches = new ArrayList<>();
        List<LedgerEntry> openLedger = new ArrayList<>();
        Map<String, BankLine> bankByRef = new HashMap<>();
        List<BankLine> openBank = new ArrayList<>();
        for (BankLine b : bank) {
            if (b.reference() != null && !b.reference().isBlank() && bankByRef.putIfAbsent(norm(b.reference()), b) == null) continue;
            openBank.add(b);
        }
        for (LedgerEntry l : ledger) {
            BankLine b = l.reference() == null ? null : bankByRef.remove(norm(l.reference()));
            if (b == null) openLedger.add(l);
            else if (b.amount().compareTo(l.amount()) == 0) matched.put(l.id(), b.id());
            else mismatches.add(new Mismatch(l, b));
        }
        openBank.addAll(bankByRef.values());

        // pass 2: amount + date proximity
        Map<BigDecimal, List<BankLine>> bankByAmount = new HashMap<>();
        for (BankLine b : openBank) bankByAmount.computeIfAbsent(b.amount().stripTrailingZeros(), k -> new ArrayList<>()).add(b);
        List<LedgerEntry> stillOpen = new ArrayList<>();
        for (LedgerEntry l : openLedger) {
            List<BankLine> candidates = bankByAmount.getOrDefault(l.amount().stripTrailingZeros(), List.of());
            BankLine best = candidates.stream()
                    .filter(b -> Math.abs(ChronoUnit.DAYS.between(l.valueDate(), b.valueDate())) <= dateToleranceDays)
                    .min(Comparator.comparingLong(b -> Math.abs(ChronoUnit.DAYS.between(l.valueDate(), b.valueDate()))))
                    .orElse(null);
            if (best == null) stillOpen.add(l);
            else { matched.put(l.id(), best.id()); candidates.remove(best); }
        }
        List<BankLine> unmatchedBank = bankByAmount.values().stream().flatMap(List::stream)
                .sorted(Comparator.comparing(BankLine::id)).toList();
        return new Report(matched, mismatches, stillOpen, unmatchedBank);
    }

    private static String norm(String ref) { return ref.replaceAll("\\s", "").toUpperCase(); }
}
