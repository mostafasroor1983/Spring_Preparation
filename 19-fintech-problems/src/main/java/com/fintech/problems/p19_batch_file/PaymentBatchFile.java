package com.fintech.problems.p19_batch_file;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/**
 * P19: bulk payment file (simplified Bacs/NACHA-like) with header, details and a trailer carrying control totals.
 * <pre>
 * H|batchId|yyyy-MM-dd
 * D|seq|iban|amount|reference
 * T|count|totalAmount
 * </pre>
 * Parsing is ALL-OR-NOTHING: any error rejects the batch (never pay half a payroll), and every error is reported
 * with its line number so operations can fix the file in one go.
 */
public final class PaymentBatchFile {
    private PaymentBatchFile() {}

    public record Payment(int seq, String iban, BigDecimal amount, String reference) {}
    public record Batch(String batchId, LocalDate date, List<Payment> payments) {}
    public record ParseResult(Batch batch, List<String> errors) {
        public boolean ok() { return errors.isEmpty(); }
    }

    public static String write(Batch b) {
        StringBuilder sb = new StringBuilder("H|" + b.batchId() + "|" + b.date() + "\n");
        BigDecimal total = BigDecimal.ZERO;
        for (Payment p : b.payments()) {
            if (p.reference().contains("|")) throw new IllegalArgumentException("delimiter in reference");
            sb.append("D|").append(p.seq()).append('|').append(p.iban()).append('|').append(p.amount().setScale(2).toPlainString()).append('|').append(p.reference()).append('\n');
            total = total.add(p.amount());
        }
        return sb.append("T|").append(b.payments().size()).append('|').append(total.setScale(2).toPlainString()).append('\n').toString();
    }

    public static ParseResult parse(String content) {
        List<String> errors = new ArrayList<>();
        String[] lines = content.split("\n", -1);
        int last = lines.length;
        while (last > 0 && lines[last - 1].isEmpty()) last--;
        if (last < 2) return new ParseResult(null, List.of("line 1: file too short"));

        String[] h = lines[0].split("\\|", -1);
        String batchId = null;
        LocalDate date = null;
        if (h.length != 3 || !h[0].equals("H")) errors.add("line 1: bad header");
        else {
            batchId = h[1];
            try { date = LocalDate.parse(h[2]); } catch (RuntimeException e) { errors.add("line 1: bad date"); }
        }

        List<Payment> payments = new ArrayList<>();
        BigDecimal total = BigDecimal.ZERO;
        int expectedSeq = 1;
        for (int i = 1; i < last - 1; i++) {
            int lineNo = i + 1;
            String[] d = lines[i].split("\\|", -1);
            if (d.length != 5 || !d[0].equals("D")) { errors.add("line " + lineNo + ": bad detail record"); continue; }
            try {
                int seq = Integer.parseInt(d[1]);
                if (seq != expectedSeq) errors.add("line " + lineNo + ": sequence " + seq + ", expected " + expectedSeq);
                expectedSeq = seq + 1;
                if (!d[3].matches("\\d{1,13}\\.\\d{2}")) { errors.add("line " + lineNo + ": bad amount '" + d[3] + "'"); continue; }
                BigDecimal amount = new BigDecimal(d[3]);
                if (amount.signum() == 0) errors.add("line " + lineNo + ": zero amount");
                if (!d[2].matches("[A-Z]{2}\\d{2}[A-Z0-9]{10,30}")) errors.add("line " + lineNo + ": bad IBAN");
                payments.add(new Payment(seq, d[2], amount, d[4]));
                total = total.add(amount);
            } catch (NumberFormatException e) {
                errors.add("line " + lineNo + ": bad sequence");
            }
        }

        String[] t = lines[last - 1].split("\\|", -1);
        if (t.length != 3 || !t[0].equals("T")) errors.add("line " + last + ": missing trailer");
        else {
            if (Integer.parseInt(t[1]) != payments.size()) errors.add("line " + last + ": trailer count " + t[1] + " != " + payments.size());
            if (new BigDecimal(t[2]).compareTo(total) != 0) errors.add("line " + last + ": trailer total " + t[2] + " != " + total.toPlainString());
        }
        return errors.isEmpty() ? new ParseResult(new Batch(batchId, date, payments), List.of()) : new ParseResult(null, errors);
    }
}
