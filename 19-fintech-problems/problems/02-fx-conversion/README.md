# P02: FX conversion with bid/ask, inverse and cross rates

**Code:** `src/main/java/com/fintech/problems/p02_fx_conversion/FxConverter.java` · **Test:** `src/test/java/com/fintech/problems/p02_fx_conversion/FxConverterTest.java`

## Problem

Convert an amount between currencies given a quote table with bid/ask; support inverse pairs and triangulation via USD.

## Approach

Direct pair: multiply by our bid. Inverse pair: divide by our ask. Otherwise convert to the pivot and on to the target, keeping full precision (DECIMAL64) and rounding once to the target currency's minor units with HALF_EVEN.

## Complexity

O(1) per conversion (at most two hops).

## Edge cases covered by the tests

- round trip must lose money (spread), never gain
- target currency precision (JPY 0 dp)
- same currency = identity
- missing rate: fail loudly

## Follow-up questions

- Where does the spread/markup belong in the model?
- How do you handle quote expiry (rate locked for 30 s at checkout)?
- Why never round intermediate legs?

## How to practise

Delete the body of `FxConverter`, keep the signatures, and make `FxConverterTest` green again in under 30 minutes. Talk through money representation (BigDecimal, minor units, rounding mode) before writing code.
