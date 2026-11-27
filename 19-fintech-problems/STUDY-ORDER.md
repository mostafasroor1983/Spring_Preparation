# 19-fintech-problems: study order

> Generated from tools/study-order/curriculum.py by tools/study-order/generate.py. Do not edit by hand.

Packages under `com.fintech.problems` are numbered in dependency order: a package only builds on lower-numbered packages, so reading them in number order never needs a concept you have not met. Convention and rules: [STUDY-ROADMAP.md](../STUDY-ROADMAP.md).

**Module prerequisites:** [07-transaction-integrity](../07-transaction-integrity/STUDY-ORDER.md).

## Dependency graph

Arrows point from prerequisite to dependent. Solid: code dependency (import), extracted from the sources. Dashed: concept prerequisite, declared in curriculum.py.

```mermaid
flowchart LR
  subgraph Money_basics["Money basics"]
    p01_money_allocation["01 Split money without losing a cent"]
    p02_fx_conversion["02 FX conversion with bid/ask, inverse and cross rates"]
    p03_webhook_signature["03 Verify PSP webhooks"]
    p04_interest_accrual["04 Interest with day-count conventions"]
    p05_amortization["05 Loan amortization schedule"]
    p06_card_numbers["06 Card number validation and masking"]
  end
  subgraph Validation_and_rules["Validation and rules"]
    p07_iban["07 IBAN validation"]
    p08_velocity_rules["08 Fraud velocity rule"]
    p09_reconciliation["09 Bank statement reconciliation"]
  end
  subgraph Algorithms_on_money["Algorithms on money"]
    p10_order_book["10 Limit order book matching"]
    p11_netting["11 Multilateral netting"]
    p12_fx_arbitrage["12 Detect FX arbitrage"]
    p13_bitemporal_balance["13 Balance as of a date (bitemporal)"]
  end
  subgraph Workflows_and_operations["Workflows and operations"]
    p14_retry_scheduler["14 Payment retry scheduler"]
    p15_chargeback_state_machine["15 Chargeback lifecycle"]
    p16_top_k_merchants["16 Top-K merchants by volume"]
    p17_duplicate_detection["17 Duplicate payment detection"]
    p18_tiered_pricing["18 Tiered pricing"]
    p19_batch_file["19 Payment batch file with control totals"]
    p20_snowflake_ids["20 Distributed unique ids"]
  end
  p04_interest_accrual -.-> p05_amortization
  p02_fx_conversion -.-> p12_fx_arbitrage
  p08_velocity_rules -.-> p17_duplicate_detection
  p01_money_allocation -.-> p18_tiered_pricing
  p07_iban -.-> p19_batch_file
```

## Packages

| # | Package | Title | Introduces | Builds on (code) | Builds on (concept) | Used by | Tests |
|---|---|---|---|---|---|---|---|
| 01 | `p01_money_allocation` | Split money without losing a cent | Work in integer minor units. | n/a | n/a | `18` | `MoneyAllocatorTest` |
| 02 | `p02_fx_conversion` | FX conversion with bid/ask, inverse and cross rates | Direct pair: multiply by our bid. | n/a | n/a | `12` | `FxConverterTest` |
| 03 | `p03_webhook_signature` | Verify PSP webhooks | HMAC-SHA256 over 'timestamp.payload' with the shared secret; constant-time compare (MessageDigest.isEqual); reject if |now - t| exceeds the tolerance; remember event ids (bounded LRU) to reject replays inside the window. | n/a | n/a | n/a | `WebhookVerifierTest` |
| 04 | `p04_interest_accrual` | Interest with day-count conventions | Count days by convention, multiply principal x rate x days / basis in DECIMAL128, round once at the end. | n/a | n/a | `05` | `InterestCalculatorTest` |
| 05 | `p05_amortization` | Loan amortization schedule | Payment = P x r / (1 - (1 + r)^-n). | n/a | `04` (amortization interest uses the same day-count/rounding discipline) | n/a | `AmortizationScheduleTest` |
| 06 | `p06_card_numbers` | Card number validation and masking | Luhn checksum (double every second digit from the right), IIN ranges (Visa 4, Mastercard 51-55 and 2221-2720, Amex 34/37) with length checks, mask to first 6 + last 4. | n/a | n/a | n/a | `CardNumbersTest` |
| 07 | `p07_iban` | IBAN validation | Normalise, check country length, move the first 4 chars to the end, map letters A=10..Z=35 and compute mod 97 piecewise (no BigInteger); valid iff remainder is 1. | n/a | n/a | `19` | `IbanTest` |
| 08 | `p08_velocity_rules` | Fraud velocity rule | Per card, a deque of (time, amount) and a running total; evict expired events on each check; only approved attempts consume budget. | n/a | n/a | `17` | `VelocityCheckerTest` |
| 09 | `p09_reconciliation` | Bank statement reconciliation | Pass 1: hash join on normalised reference; same reference with a different amount is an AMOUNT_MISMATCH. | n/a | n/a | n/a | `StatementReconcilerTest` |
| 10 | `p10_order_book` | Limit order book matching | Two TreeMaps of price levels (bids descending, asks ascending), FIFO queue per level. | n/a | n/a | n/a | `OrderBookTest` |
| 11 | `p11_netting` | Multilateral netting | Net position per participant (sum is zero), then greedily match the largest payer with the largest receiver using two heaps. | n/a | n/a | n/a | `NettingTest` |
| 12 | `p12_fx_arbitrage` | Detect FX arbitrage | Weight each edge -ln(rate); a profitable cycle is a negative cycle. | n/a | `02` (arbitrage edges are the FX rates (bid/ask) from P02) | n/a | `ArbitrageDetectorTest` |
| 13 | `p13_bitemporal_balance` | Balance as of a date (bitemporal) | Postings sorted by value time with prefix sums: binary search for current-knowledge queries. | n/a | n/a | n/a | `BitemporalBalanceTest` |
| 14 | `p14_retry_scheduler` | Payment retry scheduler | Min-heap keyed by next due time; runDue pops due items, applies the attempt and reschedules with base x 2^(n-1) capped; FATAL or max attempts go to the dead-letter list. | n/a | n/a | n/a | `PaymentRetrySchedulerTest` |
| 15 | `p15_chargeback_state_machine` | Chargeback lifecycle | Explicit transition table (EnumMap of allowed targets), guarded moves that throw on illegal transitions, a scheduled expiry that auto-accepts after the response window, provisional merchant debit reversed only on WON. | n/a | n/a | n/a | `ChargebackTest` |
| 16 | `p16_top_k_merchants` | Top-K merchants by volume | Aggregate in a hash map; for a query keep a size-K min-heap of (volume, merchant) and output it sorted. | n/a | n/a | n/a | `TopMerchantsTest` |
| 17 | `p17_duplicate_detection` | Duplicate payment detection | Key by debtor+creditor+amount; keep a per-key deque of recent payments in a time window; same normalised reference = DUPLICATE (block), otherwise SUSPECTED (hold for confirmation). | n/a | `08` (same sliding-window per-key deque as velocity rules) | n/a | `DuplicatePaymentDetectorTest` |
| 18 | `p18_tiered_pricing` | Tiered pricing | Marginal: sum each slice x its tier rate. | n/a | `01` (rounding and allocation discipline for fees) | n/a | `TieredPricingTest` |
| 19 | `p19_batch_file` | Payment batch file with control totals | Header/detail/trailer format; parser validates structure, sequence, amount format, IBAN shape and the trailer's count and total; all errors collected with line numbers; all-or-nothing result. | n/a | `07` (batch details carry IBANs validated as in P07) | n/a | `PaymentBatchFileTest` |
| 20 | `p20_snowflake_ids` | Distributed unique ids | 41 bits of milliseconds since a custom epoch, 10 bits node id, 12 bits per-ms sequence; synchronized generator; spin to the next ms on sequence overflow; tolerate small backwards clock steps, refuse large ones. | n/a | n/a | n/a | `SnowflakeIdGeneratorTest` |

Module root `com.fintech.problems`: `FintechProblemsApplication`. The root holds only the entry point and wiring: it may use every package, and no package may depend on it.

## Stages and checkpoints

Finish every checkpoint in a stage before starting the next one: the next stage builds on it.

### Stage 1: Money basics

- [ ] **01 Split money without losing a cent** (`p01_money_allocation`): Rewrite MoneyAllocator from empty method bodies; MoneyAllocatorTest green in 30 minutes; answer the follow-ups in problems/01-money-allocation/README.md.
- [ ] **02 FX conversion with bid/ask, inverse and cross rates** (`p02_fx_conversion`): Rewrite FxConverter from empty method bodies; FxConverterTest green in 30 minutes; answer the follow-ups in problems/02-fx-conversion/README.md.
- [ ] **03 Verify PSP webhooks** (`p03_webhook_signature`): Rewrite WebhookVerifier from empty method bodies; WebhookVerifierTest green in 30 minutes; answer the follow-ups in problems/03-webhook-signature/README.md.
- [ ] **04 Interest with day-count conventions** (`p04_interest_accrual`): Rewrite InterestCalculator from empty method bodies; InterestCalculatorTest green in 30 minutes; answer the follow-ups in problems/04-interest-accrual/README.md.
- [ ] **05 Loan amortization schedule** (`p05_amortization`): Rewrite AmortizationSchedule from empty method bodies; AmortizationScheduleTest green in 30 minutes; answer the follow-ups in problems/05-amortization/README.md.
- [ ] **06 Card number validation and masking** (`p06_card_numbers`): Rewrite CardNumbers from empty method bodies; CardNumbersTest green in 30 minutes; answer the follow-ups in problems/06-card-numbers/README.md.

### Stage 2: Validation and rules

- [ ] **07 IBAN validation** (`p07_iban`): Rewrite Iban from empty method bodies; IbanTest green in 30 minutes; answer the follow-ups in problems/07-iban/README.md.
- [ ] **08 Fraud velocity rule** (`p08_velocity_rules`): Rewrite VelocityChecker from empty method bodies; VelocityCheckerTest green in 30 minutes; answer the follow-ups in problems/08-velocity-rules/README.md.
- [ ] **09 Bank statement reconciliation** (`p09_reconciliation`): Rewrite StatementReconciler from empty method bodies; StatementReconcilerTest green in 30 minutes; answer the follow-ups in problems/09-reconciliation/README.md.

### Stage 3: Algorithms on money

- [ ] **10 Limit order book matching** (`p10_order_book`): Rewrite OrderBook from empty method bodies; OrderBookTest green in 30 minutes; answer the follow-ups in problems/10-order-book/README.md.
- [ ] **11 Multilateral netting** (`p11_netting`): Rewrite Netting from empty method bodies; NettingTest green in 30 minutes; answer the follow-ups in problems/11-netting/README.md.
- [ ] **12 Detect FX arbitrage** (`p12_fx_arbitrage`): Rewrite ArbitrageDetector from empty method bodies; ArbitrageDetectorTest green in 30 minutes; answer the follow-ups in problems/12-fx-arbitrage/README.md.
- [ ] **13 Balance as of a date (bitemporal)** (`p13_bitemporal_balance`): Rewrite BitemporalBalance from empty method bodies; BitemporalBalanceTest green in 30 minutes; answer the follow-ups in problems/13-bitemporal-balance/README.md.

### Stage 4: Workflows and operations

- [ ] **14 Payment retry scheduler** (`p14_retry_scheduler`): Rewrite PaymentRetryScheduler from empty method bodies; PaymentRetrySchedulerTest green in 30 minutes; answer the follow-ups in problems/14-retry-scheduler/README.md.
- [ ] **15 Chargeback lifecycle** (`p15_chargeback_state_machine`): Rewrite Chargeback from empty method bodies; ChargebackTest green in 30 minutes; answer the follow-ups in problems/15-chargeback-state-machine/README.md.
- [ ] **16 Top-K merchants by volume** (`p16_top_k_merchants`): Rewrite TopMerchants from empty method bodies; TopMerchantsTest green in 30 minutes; answer the follow-ups in problems/16-top-k-merchants/README.md.
- [ ] **17 Duplicate payment detection** (`p17_duplicate_detection`): Rewrite DuplicatePaymentDetector from empty method bodies; DuplicatePaymentDetectorTest green in 30 minutes; answer the follow-ups in problems/17-duplicate-detection/README.md.
- [ ] **18 Tiered pricing** (`p18_tiered_pricing`): Rewrite TieredPricing from empty method bodies; TieredPricingTest green in 30 minutes; answer the follow-ups in problems/18-tiered-pricing/README.md.
- [ ] **19 Payment batch file with control totals** (`p19_batch_file`): Rewrite PaymentBatchFile from empty method bodies; PaymentBatchFileTest green in 30 minutes; answer the follow-ups in problems/19-batch-file/README.md.
- [ ] **20 Distributed unique ids** (`p20_snowflake_ids`): Rewrite SnowflakeIdGenerator from empty method bodies; SnowflakeIdGeneratorTest green in 30 minutes; answer the follow-ups in problems/20-snowflake-ids/README.md.
