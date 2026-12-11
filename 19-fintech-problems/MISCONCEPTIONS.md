# 19 Fintech Coding Problems: Misconceptions and Advanced Topics

> The wrong first answers that interviewers wait for in money problems (rounding, FX, signatures, interest, card data, reconciliation, ids), why they fail, the minimal correct approach, and the test that proves it.
> Companion docs: [README](README.md) · [INTERVIEW-GUIDE](INTERVIEW-GUIDE.md) · [STUDY-ORDER](STUDY-ORDER.md) · per-problem READMEs in `problems/NN-*/`

Each entry: **Myth**, then why it fails, a minimal example (wrong, then right), the rule, and the test that proves it.

---

## Misconceptions

### M1. "Split 100.00 three ways: divide and round each part." (P01)

**Why it fails.** 100.00 / 3 rounded HALF_UP gives 33.33 × 3 = 99.99, so a cent disappears. "Fix the last part" instead biases one party systematically, and breaks when that party's ratio is 0.

```java
parts = ratios.map(r -> total.multiply(r).divide(sum, 2, HALF_UP))      // Wrong: sum ≠ total

// Right: the largest-remainder method, in integer minor units
long cents = 10000; floor each share → 3333, 3333, 3333 (= 9999)
hand the 1 leftover cent to the largest remainder (ties: the earliest party) → 3334, 3333, 3333
```

**Rule.** Allocate in minor units, floor, then distribute the remainder deterministically. Assert that Σ parts = total for random inputs.

**Proven by:** `MoneyAllocatorTest.neverLosesOrCreatesACent`, `MoneyAllocatorTest.splitsEvenlyAndGivesTheExtraCentToTheFirstParties`, `MoneyAllocatorTest.allocatesByRatioUsingLargestRemainder`

### M2. "Use the mid rate both ways; it's fair." (P02)

**Why it fails.** If you buy and sell at the same rate, a client converting EUR→USD→EUR loses nothing, and with any rounding in their favour, they *gain*: free arbitrage against you. Rounding in the middle of a cross-rate chain compounds the error.

**Rule.** The customer gets the side of the spread that favours the provider: multiply by the bid for a direct pair, divide by the ask for the inverse. Keep full precision through the chain and round once at the end.

**Proven by:** `FxConverterTest.roundTripNeverGainsMoney`, `FxConverterTest.directInverseAndCross`, `FxConverterTest.unknownPairFailsLoudly`

### M3. "Verify the webhook by comparing signatures with `equals`." (P03)

**Why it fails.** Three separate holes:
1. **Timing.** `String.equals` stops at the first different character, so response timing leaks how much of a forged signature is right.
2. **Replay.** A valid signature can be replayed forever unless the timestamp is checked.
3. **Re-serialisation.** Re-serialising the JSON before hashing changes the bytes, so legitimate webhooks fail.

```java
expected.equals(received)                                                  // Wrong: timing oracle
MessageDigest.isEqual(expectedBytes, receivedBytes)                       // Right: constant time
&& Math.abs(now - timestamp) <= tolerance                                 // plus a replay window, over the RAW body
```

**Rule.** Use an HMAC over the raw bytes, compare in constant time, check a timestamp window, and deduplicate by event id.

**Proven by:** `WebhookVerifierTest.tamperedPayloadOrWrongSecretFails`, `WebhookVerifierTest.oldCaptureIsStaleAndGarbageIsMalformed`, `WebhookVerifierTest.validSignatureIsAcceptedOnce`

### M4. "Interest is principal × rate × days / 365." (P04)

**Why it fails.** Contracts specify a **day-count convention**: ACT/365, ACT/360 (money markets pay about 1.4% more for the same period), or 30/360 (every month is 30 days). The same period gives different answers, and using the wrong one is a contractual error.

**Rule.** Parameterise by convention, compute at high precision, and round once at the end (or wherever the contract says).

**Proven by:** `InterestCalculatorTest.conventionsGiveDifferentAnswersForTheSamePeriod`, `InterestCalculatorTest.thirty360TreatsMonthEndsUniformly`, `InterestCalculatorTest.invalidPeriod`

### M5. "Luhn-valid means it's a real card, and masking to the last 4 is enough for logs." (P06, P07)

**Why it fails.**
- **Luhn** catches typos (single digits, most adjacent swaps), not fraud: anyone can generate Luhn-valid numbers. A valid **IBAN** checksum doesn't mean the account exists either.
- **Masking.** PCI DSS allows at most the first 6 and last 4 digits, and full PANs must never reach logs at all.

**Rule.** Checksums are input validation. Existence and ownership come from the network or the bank (authorisation, Confirmation of Payee). Mask at the source and tokenise storage.

**Proven by:** `CardNumbersTest.maskingAndInputValidation`, `IbanTest.transpositionOfAdjacentDigitsIsCaught`, `IbanTest.invalidIbans`

### M6. "Reconciliation is a join on amount." (P09)

**Why it fails.** Many payments share an amount (9.99 subscriptions), so an amount join pairs the wrong lines. A greedy fuzzy match can also let **one** bank line satisfy **two** ledger entries, hiding a missing payment.

**Rule.**
1. Match exactly on the normalised reference first. Same reference with a different amount means AMOUNT_MISMATCH.
2. Then fuzzy-match on amount and date tolerance, **one-to-one**, closest date first.
3. Everything left over is an exception with an owner.

**Proven by:** `StatementReconcilerTest.oneBankLineCanNeverSatisfyTwoLedgerEntries`, `StatementReconcilerTest.exactFuzzyMismatchAndUnmatched`

### M7. "A velocity limit just counts transactions in the window." (P08)

**Why it fails.**
- **Declined attempts** should not consume the customer's budget, or a fraudster's declined attempts block the real customer.
- **Concurrent requests** on one card can all read "under the limit" and all pass.

**Rule.** Use a per-card sliding window, approved attempts only, with check-and-record atomic per card.

**Proven by:** `VelocityCheckerTest.amountLimitAndDeclinesDoNotConsumeBudget`, `VelocityCheckerTest.concurrentBurstOnOneCardAllowsExactlyTheLimit`, `VelocityCheckerTest.countLimitThenWindowSlides`

### M8. "Timestamps make unique ids." (P20)

**Why it fails.** Two requests in the same millisecond, or on two nodes, collide. A clock stepping backwards (NTP) replays old timestamps, giving duplicates.

**Rule.** Use the Snowflake layout: timestamp + node id + per-millisecond sequence. Wait for the next millisecond on sequence overflow, tolerate small backward steps by waiting, and refuse large ones.

**Proven by:** `SnowflakeIdGeneratorTest.uniqueAndMonotonicUnderConcurrency`, `SnowflakeIdGeneratorTest.failureInjection_clockJumpsBackwards`, `SnowflakeIdGeneratorTest.sequenceOverflowWaitsForTheNextMillisecond`

---

## Advanced topics made clear

### A1. Bitemporal data: "what did we know, and when?" (P13)

Each posting has a **value time** (when it takes economic effect) and a **recorded time** (when we learned about it). A backdated correction changes the balance as of a past date, *but* a report produced last month must still be reproducible. So the query takes both coordinates: `value_time <= V AND recorded_time <= K`.

**Proven by:** `BitemporalBalanceTest.backdatedCorrectionChangesHistoryButPastReportsAreReproducible`

### A2. FX arbitrage as a graph problem (P12)

Convert rates to edge weights `w = -ln(rate)`. A cycle whose rates multiply to more than 1 becomes a cycle with negative total weight, which Bellman-Ford detects in O(V·E). Real profit then has to survive the spreads, fees and quote latency.

**Proven by:** `ArbitrageDetectorTest.mispricedRateCreatesAProfitableCycle`, `ArbitrageDetectorTest.consistentMarketHasNoArbitrage`

### A3. State machines beat flags (P15)

A chargeback moves through defined states with deadlines. An explicit transition table makes illegal moves *impossible* rather than "checked somewhere". The expiry rule (auto-accept after the response window) becomes testable with an injected clock.

**Proven by:** `ChargebackTest.illegalTransitionsAndMissingEvidenceAreRejected`, `ChargebackTest.deadlineAutoAcceptsAndBlocksLateRepresentment`

### A4. Control totals catch what parsing misses (P19)

A batch file's trailer carries the record count and the amount total. Recomputing them catches dropped lines and tampered amounts that each look well-formed on their own. Collect *all* errors with line numbers, and accept or reject the whole file.

**Proven by:** `PaymentBatchFileTest.failureInjection_tamperedAmountIsCaughtByControlTotal`, `PaymentBatchFileTest.failureInjection_droppedLineAndBadRecordsAreAllReportedWithLineNumbers`

---

## Takeaway

1. Money: minor units or `BigDecimal`, round once, and prove Σ parts = total.
2. Spreads always favour the provider, and day counts follow the contract.
3. Signatures use constant-time comparison over raw bytes, with a replay window.
4. Checksums validate input, they don't prove existence.
5. Reconcile one-to-one, rate-limit atomically, and build ids from time + node + sequence.
