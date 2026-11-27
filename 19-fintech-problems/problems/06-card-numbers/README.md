# P06: Card number validation and masking

**Code:** `src/main/java/com/fintech/problems/p06_card_numbers/CardNumbers.java` · **Test:** `src/test/java/com/fintech/problems/p06_card_numbers/CardNumbersTest.java`

## Problem

Validate a PAN, detect the brand and mask it for display/logs.

## Approach

Luhn checksum (double every second digit from the right), IIN ranges (Visa 4, Mastercard 51-55 and 2221-2720, Amex 34/37) with length checks, mask to first 6 + last 4.

## Complexity

O(digits).

## Edge cases covered by the tests

- spaces and dashes
- Mastercard 2-series
- Luhn only catches typos, not fraud
- never log full PANs (PCI DSS)

## Follow-up questions

- Tokenisation vs encryption for stored PANs?
- How do you keep PANs out of logs? (masking converters, data classification, scanning)

## How to practise

Delete the body of `CardNumbers`, keep the signatures, and make `CardNumbersTest` green again in under 30 minutes. Talk through money representation (BigDecimal, minor units, rounding mode) before writing code.
