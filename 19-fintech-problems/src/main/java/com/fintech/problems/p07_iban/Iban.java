package com.fintech.problems.p07_iban;

import java.util.Map;

/** P07: IBAN validation (ISO 13616 / mod-97, ISO 7064) and check-digit generation. */
public final class Iban {
    private Iban() {}

    private static final Map<String, Integer> LENGTHS = Map.of("GB", 22, "DE", 22, "FR", 27, "NL", 18, "AE", 23, "ES", 24, "IT", 27, "CH", 21);

    public static String normalize(String iban) {
        return iban.replace(" ", "").toUpperCase();
    }

    public static boolean isValid(String raw) {
        String iban = normalize(raw);
        if (!iban.matches("[A-Z]{2}\\d{2}[A-Z0-9]{1,30}")) return false;
        Integer len = LENGTHS.get(iban.substring(0, 2));
        if (len == null || iban.length() != len) return false;
        return mod97(iban.substring(4) + iban.substring(0, 4)) == 1;
    }

    /** Compute the two check digits for country + BBAN. */
    public static String withCheckDigits(String country, String bban) {
        int check = 98 - mod97(normalize(bban) + country + "00");
        return country + String.format("%02d", check) + normalize(bban);
    }

    /** Piecewise mod 97 so we never need a BigInteger for a 30+ digit number. */
    static int mod97(String s) {
        int rem = 0;
        for (char c : s.toCharArray()) {
            int v = Character.isDigit(c) ? c - '0' : c - 'A' + 10;   // A=10 ... Z=35
            rem = v >= 10 ? (rem * 100 + v) % 97 : (rem * 10 + v) % 97;
        }
        return rem;
    }

    public static String format(String raw) {
        return normalize(raw).replaceAll("(.{4})(?!$)", "$1 ");
    }
}
