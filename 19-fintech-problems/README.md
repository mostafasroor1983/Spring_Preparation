# 19 Twenty fintech problems

**Package:** `com.fintech.problems.pNN` · **Run:** `mvn -q test -pl 19-fintech-problems`

**Study order (dependency-numbered packages, stages, checkpoints):** [STUDY-ORDER.md](STUDY-ORDER.md) · **Misconceptions and advanced topics:** [MISCONCEPTIONS.md](MISCONCEPTIONS.md) · **Deep-dive study guide:** [INTERVIEW-GUIDE.md](INTERVIEW-GUIDE.md) (concepts, code map, pitfalls, graded interview Q&A, drills).

Plain Java on purpose: this is what a whiteboard/pairing round looks like. Each problem has code (`src/main/java/.../pNN`), tests (`src/test/java/.../pNN`) and its own README in `problems/NN-name/`. Practise by deleting the implementation and re-writing it against the tests.

| # | Problem | Class | Core idea |
|---|---|---|---|
| 01 | [Split money without losing a cent](problems/01-money-allocation/README.md) | `MoneyAllocator` | Work in integer minor units. |
| 02 | [FX conversion with bid/ask, inverse and cross rates](problems/02-fx-conversion/README.md) | `FxConverter` | Direct pair: multiply by our bid. |
| 03 | [Verify PSP webhooks](problems/03-webhook-signature/README.md) | `WebhookVerifier` | HMAC-SHA256 over 'timestamp. |
| 04 | [Interest with day-count conventions](problems/04-interest-accrual/README.md) | `InterestCalculator` | Count days by convention, multiply principal x rate x days / basis in DECIMAL128, round once at the end. |
| 05 | [Loan amortization schedule](problems/05-amortization/README.md) | `AmortizationSchedule` | Payment = P x r / (1 - (1 + r)^-n). |
| 06 | [Card number validation and masking](problems/06-card-numbers/README.md) | `CardNumbers` | Luhn checksum (double every second digit from the right), IIN ranges (Visa 4, Mastercard 51-55 and 2221-2720, Amex 34/37) with length checks, mask to first 6 + last 4. |
| 07 | [IBAN validation](problems/07-iban/README.md) | `Iban` | Normalise, check country length, move the first 4 chars to the end, map letters A=10. |
| 08 | [Fraud velocity rule](problems/08-velocity-rules/README.md) | `VelocityChecker` | Per card, a deque of (time, amount) and a running total; evict expired events on each check; only approved attempts consume budget. |
| 09 | [Bank statement reconciliation](problems/09-reconciliation/README.md) | `StatementReconciler` | Pass 1: hash join on normalised reference; same reference with a different amount is an AMOUNT_MISMATCH. |
| 10 | [Limit order book matching](problems/10-order-book/README.md) | `OrderBook` | Two TreeMaps of price levels (bids descending, asks ascending), FIFO queue per level. |
| 11 | [Multilateral netting](problems/11-netting/README.md) | `Netting` | Net position per participant (sum is zero), then greedily match the largest payer with the largest receiver using two heaps. |
| 12 | [Detect FX arbitrage](problems/12-fx-arbitrage/README.md) | `ArbitrageDetector` | Weight each edge -ln(rate); a profitable cycle is a negative cycle. |
| 13 | [Balance as of a date (bitemporal)](problems/13-bitemporal-balance/README.md) | `BitemporalBalance` | Postings sorted by value time with prefix sums: binary search for current-knowledge queries. |
| 14 | [Payment retry scheduler](problems/14-retry-scheduler/README.md) | `PaymentRetryScheduler` | Min-heap keyed by next due time; runDue pops due items, applies the attempt and reschedules with base x 2^(n-1) capped; FATAL or max attempts go to the dead-letter list. |
| 15 | [Chargeback lifecycle](problems/15-chargeback-state-machine/README.md) | `Chargeback` | Explicit transition table (EnumMap of allowed targets), guarded moves that throw on illegal transitions, a scheduled expiry that auto-accepts after the response window, provisional merchant debit reversed only on WON. |
| 16 | [Top-K merchants by volume](problems/16-top-k-merchants/README.md) | `TopMerchants` | Aggregate in a hash map; for a query keep a size-K min-heap of (volume, merchant) and output it sorted. |
| 17 | [Duplicate payment detection](problems/17-duplicate-detection/README.md) | `DuplicatePaymentDetector` | Key by debtor+creditor+amount; keep a per-key deque of recent payments in a time window; same normalised reference = DUPLICATE (block), otherwise SUSPECTED (hold for confirmation). |
| 18 | [Tiered pricing](problems/18-tiered-pricing/README.md) | `TieredPricing` | Marginal: sum each slice x its tier rate. |
| 19 | [Payment batch file with control totals](problems/19-batch-file/README.md) | `PaymentBatchFile` | Header/detail/trailer format; parser validates structure, sequence, amount format, IBAN shape and the trailer's count and total; all errors collected with line numbers; all-or-nothing result. |
| 20 | [Distributed unique ids](problems/20-snowflake-ids/README.md) | `SnowflakeIdGenerator` | 41 bits of milliseconds since a custom epoch, 10 bits node id, 12 bits per-ms sequence; synchronized generator; spin to the next ms on sequence overflow; tolerate small backwards clock steps, refuse large ones. |

## Interview approach that works

1. Restate the problem and ask about money: currency, precision, rounding, negative amounts.
2. State invariants first (sum preserved, never overdraw, idempotent).
3. Write the test cases you will use (happy path, boundaries, failure).
4. Implement the simplest correct version; then discuss complexity, concurrency and scale.
5. Close with production concerns: persistence, idempotency, observability, audit.
