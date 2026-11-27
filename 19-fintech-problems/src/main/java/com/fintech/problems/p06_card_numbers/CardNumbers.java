package com.fintech.problems.p06_card_numbers;

/** P06: PAN validation (Luhn), brand detection by IIN range, PCI-compliant masking. */
public final class CardNumbers {
    private CardNumbers() {}

    public enum Brand { VISA, MASTERCARD, AMEX, UNKNOWN }

    public static String normalize(String pan) {
        String digits = pan.replaceAll("[ -]", "");
        if (!digits.matches("\\d{12,19}")) throw new IllegalArgumentException("PAN must be 12-19 digits");
        return digits;
    }

    public static boolean luhn(String pan) {
        String d = normalize(pan);
        int sum = 0;
        boolean dbl = false;
        for (int i = d.length() - 1; i >= 0; i--) {
            int n = d.charAt(i) - '0';
            if (dbl) { n *= 2; if (n > 9) n -= 9; }
            sum += n;
            dbl = !dbl;
        }
        return sum % 10 == 0;
    }

    public static Brand brand(String pan) {
        String d = normalize(pan);
        int two = Integer.parseInt(d.substring(0, 2)), four = Integer.parseInt(d.substring(0, 4));
        if (d.startsWith("4") && (d.length() == 13 || d.length() == 16 || d.length() == 19)) return Brand.VISA;
        if (((two >= 51 && two <= 55) || (four >= 2221 && four <= 2720)) && d.length() == 16) return Brand.MASTERCARD;
        if ((two == 34 || two == 37) && d.length() == 15) return Brand.AMEX;
        return Brand.UNKNOWN;
    }

    /** PCI DSS: at most first 6 and last 4 may be displayed. */
    public static String mask(String pan) {
        String d = normalize(pan);
        return d.substring(0, 6) + "*".repeat(d.length() - 10) + d.substring(d.length() - 4);
    }
}
