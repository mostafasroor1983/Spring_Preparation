# P07: IBAN validation

**Code:** `src/main/java/com/fintech/problems/p07_iban/Iban.java` · **Test:** `src/test/java/com/fintech/problems/p07_iban/IbanTest.java`

## Problem

Validate IBANs and generate check digits.

## Approach

Normalise, check country length, move the first 4 chars to the end, map letters A=10..Z=35 and compute mod 97 piecewise (no BigInteger); valid iff remainder is 1. Check digits = 98 - mod97(BBAN + country + '00').

## Complexity

O(length).

## Edge cases covered by the tests

- lower case and spaces
- wrong length per country
- adjacent digit transposition (caught)
- valid checksum but closed account (needs a bank lookup / confirmation of payee)

## Follow-up questions

- What does mod 97 detect? (all single errors and almost all transpositions)
- Confirmation of Payee / Verification of Payee: name matching to stop APP fraud

## How to practise

Delete the body of `Iban`, keep the signatures, and make `IbanTest` green again in under 30 minutes. Talk through money representation (BigDecimal, minor units, rounding mode) before writing code.
