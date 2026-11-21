# 19 Fintech Coding Problems: Interview Guide

> Twenty whiteboard and pair-programming problems drawn from real payment systems. Each one has code, tests and its own README in `problems/NN-*/README.md`. This guide adds what an interviewer will probe: the clarifying questions to ask, the key insight, complexity, and **follow-up questions with answers**.
> Code: `com.fintech.problems.pNN` · Run: `mvn -q test -pl 19-fintech-problems`

---

## 1. How to run a fintech coding round

1. **Clarify money first.** Ask about the currency and its minor units (JPY 0, USD 2, BHD 3), the rounding mode and *when* to round, negative amounts (refunds), maximum values, and time zones.
2. **State the invariants aloud.** "Parts sum to the total." "Never overdraw." "Idempotent." "Every posting balances."
3. **List test cases first:** the happy path, boundaries (0, 1 minor unit, max), and invalid input.
4. **Write the simplest correct solution,** then discuss complexity, concurrency, persistence and scale.
5. **Close with production concerns:** idempotency, audit, observability, and failure modes.

**Money rules for every problem:**
- Use `BigDecimal` with explicit scale and `RoundingMode`, or `long` minor units.
- Compare with `compareTo`.
- Never use `double` for money. Use `MathContext.DECIMAL128` for intermediate maths.
- Round **once**, at the end.

---

## 2. The problems

### P01 Money allocation (`MoneyAllocator`)
**Prompt.** Split 100.00 three ways, or by 70/30, so that the parts sum exactly to the total.

**Insight.** Work in integer minor units, and floor each share. Hand out the leftover units one at a time to the largest remainders (the largest-remainder or Hamilton method). For refunds, allocate the absolute value and negate.

**Complexity.** O(n log n).

**Follow-ups.**
- *Why not round each part HALF_UP?* The parts can sum to 100.01 or 99.99. Fixing the last item instead biases one party systematically.
- *Ties in remainders?* Use a deterministic rule (the earliest party) so results are reproducible and auditable.
- *Input with more decimals than the currency allows?* Reject it. Never round silently.

### P02 FX conversion (`FxConverter`)
**Prompt.** Convert using bid/ask quotes, including inverse pairs and crosses through USD.

**Insight.**
- Direct pair: multiply by our *bid* when we buy the base currency from the customer.
- Inverse pair: divide by the *ask*.
- Cross rates go through a pivot currency, with the spreads compounding.
- Keep full precision internally (`DECIMAL64` in this code), and round once to the target currency's minor units with HALF_EVEN.

**Follow-ups.**
- *Why does the customer always get the worse side?* The spread is the provider's margin and covers risk. Using mid both ways gives free arbitrage.
- *Stale quotes?* Every quote carries a timestamp and validity window. Reject expired quotes, and lock the rate for N seconds at quote time.
- *Where does precision get lost?* Dividing (inverse) and chaining (cross). Keep full precision until the final rounding.

### P03 Webhook signature verification (`WebhookVerifier`)
**Prompt.** Verify PSP webhooks signed with HMAC-SHA256 over `timestamp.payload`.

**Insight.**
- Recompute the HMAC over the **raw** body bytes and compare in constant time (`MessageDigest.isEqual`).
- Reject timestamps outside a tolerance window (replay protection).
- Support multiple active secrets for rotation.

**Follow-ups.**
- *Why constant-time comparison?* `String.equals` exits early, so timing leaks how many leading bytes matched. An attacker can then forge byte by byte.
- *Why the raw body?* Re-serialising JSON changes whitespace and key order, so the signature no longer matches.
- *Replay inside the window?* De-duplicate by event id (an inbox, module 10).

### P04 Interest accrual (`InterestCalculator`)
**Prompt.** Accrue interest using day-count conventions: ACT/365, ACT/360, 30/360.

**Insight.** Count days by convention, then compute principal × rate × days / basis in DECIMAL128 and round once at the end.

**Follow-ups.**
- *Why does ACT/360 pay more than ACT/365?* The same days are divided by a smaller basis, which means about 1.4% more interest. Money markets use it.
- *Daily accrual with daily rounding vs a period total?* The two differ by cents. Contracts specify which. Banks often accrue unrounded daily and round at posting.
- *Leap years?* ACT/ACT variants split the period by year.

### P05 Amortization schedule (`AmortizationSchedule`)
**Prompt.** Produce a fixed-payment loan schedule.

**Insight.**
- Payment = P × r / (1 − (1 + r)^−n).
- Each period: interest = balance × r (rounded), principal = payment − interest.
- **The last payment absorbs the rounding residue,** so the balance ends at exactly 0.

**Follow-ups.**
- *Zero interest?* The formula divides by zero. Special-case it as P / n.
- *Prove the schedule is right?* Σ principal = P, the final balance is 0, and each balance decreases.
- *Early repayment?* Recompute with a new n, or with a new payment.

### P06 Card numbers (`CardNumbers`)
**Prompt.** Validate a PAN, detect the brand, and mask it.

**Insight.**
- Luhn: double every second digit from the right, subtract 9 if over 9, and the sum must be divisible by 10.
- IIN ranges: Visa 4; Mastercard 51–55 and 2221–2720; Amex 34/37, plus length checks.
- Mask to the first 6 and last 4 digits.

**Follow-ups.**
- *What does Luhn catch?* All single-digit errors and most adjacent transpositions. It is not security.
- *PCI DSS implications?* Never log a full PAN. Store tokens, not PANs. Masking is limited to first 6 / last 4 at most. Keep the cardholder data environment small (tokenisation via the PSP).

### P07 IBAN (`Iban`)
**Prompt.** Validate an IBAN.

**Insight.**
1. Normalise (strip spaces, uppercase).
2. Check the country-specific length.
3. Move the first 4 characters to the end.
4. Map letters to numbers (A=10 … Z=35).
5. Compute mod 97 incrementally, chunk by chunk, to avoid huge numbers. The result must equal 1.

**Follow-ups.**
- *Why compute mod 97 incrementally?* The number has around 30 digits. You can use `BigInteger` or process digits with `(acc × 10 + d) % 97`.
- *Does a valid IBAN mean the account exists?* No. It only means the checksum and format are valid. Use Confirmation of Payee or a verification of payee service.

### P08 Velocity rule (`VelocityChecker`)
**Prompt.** Decline if a card exceeds N transactions or X amount within a sliding window.

**Insight.**
- Keep a per-card deque of (time, amount) with a running total.
- Evict expired entries on each check.
- **Only approved attempts consume budget.**
- Use the injected clock.

**Complexity.** O(1) amortised.

**Follow-ups.**
- *Distributed?* Use a Redis sorted set per card (`ZADD`, `ZREMRANGEBYSCORE`) in a Lua script, or a stream processor (Flink) keyed by card.
- *Memory?* Evict idle cards with a TTL.
- *Out-of-order events?* Use event time with a watermark.

### P09 Statement reconciliation (`StatementReconciler`)
**Prompt.** Match ledger entries against bank statement lines.

**Insight.**
- **Pass 1:** hash join on the normalised reference. Same reference with a different amount is an `AMOUNT_MISMATCH`.
- **Pass 2:** for lines without a reference, match on amount + date ± tolerance.
- Report `MATCHED`, `MISSING_IN_BANK`, `MISSING_IN_LEDGER` and `AMOUNT_MISMATCH`.

**Follow-ups.**
- *One-to-many matching?* A bank batch credit equals the sum of N ledger entries. That is subset-sum, so bound it by date and counterparty.
- *Scale?* Partition by account and date. Sort-merge on (amount, date) for the fuzzy pass.
- *Breaks?* Raise cases with owners. Never auto-correct.

### P10 Order book (`OrderBook`)
**Prompt.** Implement a limit order book with price-time priority matching.

**Insight.**
- Two `TreeMap<price, Deque<Order>>`: bids in descending order, asks in ascending order.
- Incoming orders match against the best opposite level while prices cross.
- Partial fills, and the remainder rests on the book.

**Complexity.** O(log P) per level operation.

**Follow-ups.**
- *Cancel in O(1)?* Keep a `HashMap<orderId, node>` with intrusive doubly-linked lists per level.
- *Why `BigDecimal` or long ticks for price?* Exact equality is needed for price-level keys.
- *Market orders?* Match until filled or the book is exhausted. Never rest.
- *Low latency?* A single-threaded matching engine per instrument (LMAX Disruptor style), with event sourcing for recovery.

### P11 Multilateral netting (`Netting`)
**Prompt.** Reduce N×N obligations to the fewest payments.

**Insight.**
- Compute each participant's net position. The positions sum to zero.
- Greedily match the largest payer with the largest receiver, using two heaps.
- At most N−1 payments.

**Follow-ups.**
- *Is greedy optimal?* It gives at most N−1 payments. The true minimum is NP-hard: partition into zero-sum subsets.
- *Invariant to test?* Net positions are the same before and after settlement. The test checks `netPositions(settle(obligations))`.
- *Real use?* CLS for FX, card scheme settlement, and intercompany netting.

### P12 FX arbitrage (`ArbitrageDetector`)
**Prompt.** Detect a cycle of conversions that yields a profit.

**Insight.** Weight each edge as −ln(rate). A product of rates above 1 is a negative-weight cycle, so run Bellman-Ford (V−1 relaxations, then one more pass to detect the cycle) and reconstruct it through predecessors.

**Complexity.** O(V·E).

**Follow-ups.**
- *Why logarithms?* They turn a product into a sum, so shortest-path algorithms apply.
- *Real profit after spreads and fees?* Use bid/ask edges, subtract fees, and include quote latency. Most detected cycles disappear in practice.

### P13 Bitemporal balance (`BitemporalBalance`)
**Prompt.** What was the balance as of value date V, as known at time K?

**Insight.**
- Postings have a value time (when the movement takes economic effect) and a recorded time (when we learned about it).
- **Current-knowledge queries:** sort by value time with prefix sums, and binary search.
- **Historical-knowledge queries:** filter by recorded time ≤ K, then sum.

**Follow-ups.**
- *Why do banks need this?* Backdated corrections, regulatory restatements, and "what did we report on March 31?" audits.
- *SQL?* `WHERE value_date <= :v AND recorded_at <= :k`, with indexes on both.

### P14 Retry scheduler (`PaymentRetryScheduler`)
**Prompt.** Schedule failed payments for retry with exponential backoff.

**Insight.**
- A min-heap keyed by next due time.
- `runDue` pops the due items, attempts each, and reschedules with base × 2^(n−1), capped.
- FATAL errors, or reaching max attempts, go to a dead-letter list.

**Follow-ups.**
- *Persistence?* A DB table with `next_attempt_at`, indexed, claimed with `SKIP LOCKED` (module 06).
- *Jitter?* Add it to avoid synchronised retries.
- *Card retries?* Scheme rules limit them, and the response code determines whether a retry is allowed at all.

### P15 Chargeback lifecycle (`Chargeback`)
**Prompt.** Model the dispute state machine.

**Insight.**
- An explicit transition table (an `EnumMap` of allowed targets).
- Guarded moves that throw on illegal transitions.
- An expiry job that auto-accepts after the response window.
- A provisional merchant debit that is reversed only if the merchant wins.

**Follow-ups.**
- *Why an explicit table instead of `if`s?* It is auditable and testable exhaustively, and illegal states become impossible.
- *Concurrency?* Two operators acting at once. Use optimistic locking (`@Version`) on the dispute.
- *Persistence?* Store state plus a history of transitions (an audit trail).

### P16 Top-K merchants (`TopMerchants`)
**Prompt.** Return the top K merchants by volume.

**Insight.** Aggregate volumes in a `HashMap`. For a query, keep a size-K min-heap and output it sorted.

**Complexity.** O(N log K).

**Follow-ups.**
- *Streaming, at scale?* Count-Min Sketch plus a heap (approximate), or windowed aggregation in Kafka Streams or Flink.
- *Ties?* Use a secondary key (merchant id) for deterministic output.

### P17 Duplicate payment detection (`DuplicatePaymentDetector`)
**Prompt.** Flag likely duplicate payments.

**Insight.**
- Key by debtor + creditor + amount, and keep a per-key deque of payments within a time window.
- Same normalised reference means `DUPLICATE` (block).
- Same key with a different reference means `SUSPECTED` (hold and ask for confirmation).

**Follow-ups.**
- *How is this different from idempotency keys?* Idempotency protects against *technical* retries with the same key. This catches *human* duplicates: the same invoice paid twice with different keys.
- *False positives?* Payroll-like repeated amounts. Allow-list recurring payments.

### P18 Tiered pricing (`TieredPricing`)
**Prompt.** Compute fees under tiered pricing.

**Insight.** Two models:
- **Marginal:** each slice of volume is charged at its own tier rate, and the slices are summed.
- **Volume (all-units):** the whole amount is charged at the rate of the tier it reaches.

**Follow-ups.**
- *The cliff effect?* Under volume pricing, crossing a threshold can *reduce* the total fee. Marginal pricing has no cliff.
- *Monthly tiers?* Accumulate volume per merchant per period. Recompute or true-up at month end.

### P19 Batch file with control totals (`PaymentBatchFile`)
**Prompt.** Parse and validate a header/detail/trailer payment file.

**Insight.**
- Validate structure, sequence, amount format and IBAN shape.
- The trailer's count and total must match the details.
- **Collect all errors with line numbers.** The result is all-or-nothing.
- The test covers CSV newline escaping.

**Follow-ups.**
- *Why all-or-nothing?* Partially processed payroll files cause disasters and are hard to reconcile.
- *Duplicate file submission?* Use a unique file reference and a hash.
- *Huge files?* Stream the parse while checksumming. Stage the records, then commit in one step.

### P20 Snowflake IDs (`SnowflakeIdGenerator`)
**Prompt.** Generate unique, roughly time-ordered 64-bit ids without coordination.

**Insight.**
- 41 bits of milliseconds since a custom epoch, 10 bits of node id, and 12 bits of per-millisecond sequence.
- A `synchronized` generator.
- On sequence overflow, spin until the next millisecond.
- Tolerate small backwards clock steps, and refuse large ones.

**Follow-ups.**
- *Capacity?* 4096 ids per millisecond per node, 1024 nodes, and about 69 years from the epoch.
- *Node id assignment?* From configuration, a Kubernetes StatefulSet ordinal, or a lease (module 11). Duplicate node ids mean duplicate ids.
- *Alternatives?* UUIDv7 (time-ordered, no coordination, 128 bits) or DB sequences. Embedding the shard id gives sharded lookups (module 08).

---

## 3. Cross-cutting interview Q&A

**Q1. Why are integer minor units sometimes better than `BigDecimal`?**
They are faster, exact, and natural for allocation and sums. But you must carry the currency's exponent, watch for overflow (`Math.addExact`), and convert at the boundaries. `BigDecimal` is clearer for rates and interest. Many systems store minor units and compute rates in `BigDecimal`.

**Q2. Which `RoundingMode` should you use?**
Whatever the contract or regulation says. HALF_UP is common for customer-facing amounts. HALF_EVEN (banker's rounding) removes statistical bias in aggregates and is used in accounting. Document it, and round once.

**Q3. How do you make these solutions production-ready?**
Persist the state with idempotency and audit, add concurrency control, observability (metrics on declines and breaks), property tests, and limits on inputs. Scale through partitioning by key (card, account, merchant).

**Q4. How do you practise with this module?**
Delete a class's method bodies, keep the signatures, and make its test green again in under 30 minutes while talking through money representation and invariants. Then answer the follow-ups out loud.
