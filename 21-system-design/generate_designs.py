import math, os, sys, html
root = sys.argv[1]
D = os.path.join(root, "designs"); G = os.path.join(root, "diagrams")

from decimal import Decimal, ROUND_HALF_UP

def headline(distinct):
    """Short label for the index table: the text before the first ':' that is not inside **bold**."""
    head = distinct.split("**:")[0] if "**:" in distinct else distinct.split(":")[0]
    return head.replace("**", "")

def est(daily, peak, rb, years, rep):
    avg = daily/86400.0
    pk = math.ceil(avg*peak)
    st = (Decimal(daily*rb*365*years*rep) / Decimal(10**12)).quantize(Decimal("0.1"), ROUND_HALF_UP)
    wr = (Decimal(pk*rb) / Decimal(10**6)).quantize(Decimal("0.1"), ROUND_HALF_UP)
    return int(Decimal(avg).quantize(Decimal(1), ROUND_HALF_UP)), pk, st, wr

COLORS = {"client":"#E3F2FD","edge":"#EDE7F6","svc":"#E8F5E9","data":"#FFF8E1","stream":"#FCE4EC","ext":"#ECEFF1"}
STROKE = {"client":"#1565C0","edge":"#5E35B1","svc":"#2E7D32","data":"#F9A825","stream":"#AD1457","ext":"#455A64"}

def svg(name, title, nodes, edges):
    W, H, bw, bh = 1140, 640, 144, 52
    nodes = [(a, b, 30 + float(x) * 1.18, 50 + float(y) * 1.05, k) for a, b, x, y, k in nodes]
    pos = {n[0]:(n[2], n[3]) for n in nodes}
    out = [f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 {W} {H}" width="{W}" height="{H}" font-family="Helvetica, Arial, sans-serif" role="img" aria-labelledby="t">',
           f'<title id="t">{html.escape(title)}</title>',
           '<defs><marker id="arrow" viewBox="0 0 10 10" refX="9" refY="5" markerWidth="7" markerHeight="7" orient="auto-start-reverse"><path d="M0,0 L10,5 L0,10 z" fill="#37474F"/></marker></defs>',
           f'<rect width="{W}" height="{H}" fill="#FFFFFF"/>',
           f'<text x="{W/2}" y="30" text-anchor="middle" font-size="18" font-weight="bold" fill="#263238">{html.escape(title)}</text>']
    for a, b, label in edges:
        x1, y1 = pos[a]; x2, y2 = pos[b]
        cx1, cy1, cx2, cy2 = x1+bw/2, y1+bh/2, x2+bw/2, y2+bh/2
        dx, dy = cx2-cx1, cy2-cy1
        # clip to box borders
        def clip(cx, cy, dx, dy, sign):
            tx = (bw/2)/abs(dx) if dx else 1e9; ty = (bh/2)/abs(dy) if dy else 1e9
            t = min(tx, ty)
            return cx+sign*dx*t, cy+sign*dy*t
        sx, sy = clip(cx1, cy1, dx, dy, 1); ex, ey = clip(cx2, cy2, dx, dy, -1)
        out.append(f'<line x1="{sx:.0f}" y1="{sy:.0f}" x2="{ex:.0f}" y2="{ey:.0f}" stroke="#37474F" stroke-width="1.6" marker-end="url(#arrow)"/>')
        if label:
            mx, my = (sx+ex)/2, (sy+ey)/2
            out.append(f'<rect x="{mx-len(label)*3.2-4:.0f}" y="{my-9:.0f}" width="{len(label)*6.4+8:.0f}" height="16" rx="3" fill="#FFFFFF" opacity="0.9"/>')
            out.append(f'<text x="{mx:.0f}" y="{my+3:.0f}" text-anchor="middle" font-size="11" fill="#37474F">{html.escape(label)}</text>')
    for nid, label, x, y, kind in nodes:
        rx = 22 if kind == "data" else 8
        out.append(f'<rect x="{x}" y="{y}" width="{bw}" height="{bh}" rx="{rx}" fill="{COLORS[kind]}" stroke="{STROKE[kind]}" stroke-width="1.8"/>')
        lines = label.split("\\n")
        for i, l in enumerate(lines):
            yy = y + bh/2 + (i - (len(lines)-1)/2)*14 + 4
            out.append(f'<text x="{x+bw/2}" y="{yy:.0f}" text-anchor="middle" font-size="12.5" fill="#263238">{html.escape(l)}</text>')
    lx = 20
    for k, lab in [("client","client"),("edge","edge / gateway"),("svc","service"),("data","datastore"),("stream","stream / queue"),("ext","external")]:
        out.append(f'<rect x="{lx}" y="{H-30}" width="14" height="14" fill="{COLORS[k]}" stroke="{STROKE[k]}"/><text x="{lx+20}" y="{H-19}" font-size="11" fill="#455A64">{lab}</text>')
        lx += 130
    out.append('</svg>')
    open(os.path.join(G, name + ".svg"), "w").write("\n".join(out))

# ---------------------------------------------------------------- designs
designs = []
def design(**kw): designs.append(kw)

design(n="01", slug="payments-gateway", title="Payment processing gateway",
 cap=(50_000_000, 5, 1500, 7, 3), lat=0.4,
 req=["Merchants create payments (card, wallet, bank transfer) via REST; authorise, capture, refund, void.",
      "Exactly-once money movement from the merchant's point of view: idempotency keys on every mutating call.",
      "Route to multiple acquirers/PSPs with failover; 3-D Secure redirects; webhooks for async outcomes.",
      "NFR: 99.99 % availability for authorisation, p99 < 800 ms excluding the PSP, PCI DSS scope minimised, full audit."],
 storage=["`payments(id, merchant_id, idempotency_key UNIQUE(merchant_id,key), amount NUMERIC(19,4), currency, status, psp, psp_ref, version, created_at)`",
          "`payment_events(payment_id, seq, type, payload, at)` append-only state history",
          "`idempotency_keys(merchant_id, key, request_hash, response, status, expires_at)`",
          "`outbox(id, aggregate_id, type, payload, published_at)` for events/webhooks",
          "Card data never stored here: a PCI-scoped **vault** returns tokens."],
 hld="API gateway (authN, rate limits) -> Payment API (stateless) -> Payment orchestrator (state machine per payment) -> PSP adapters behind a router. PostgreSQL (partitioned by merchant) is the system of record; the outbox feeds Kafka for webhooks, ledger and analytics.",
 api=["`POST /v1/payments` (Idempotency-Key) -> 201 {id, status: requires_action|authorized|declined}",
      "`POST /v1/payments/{id}/capture` {amount} ; `POST /v1/payments/{id}/refunds` {amount, reason}",
      "`GET /v1/payments/{id}` ; webhooks `payment.authorized|captured|failed` signed with HMAC"],
 detailed=["**State machine** `CREATED -> REQUIRES_ACTION -> AUTHORIZED -> CAPTURED -> (PARTIALLY_)REFUNDED`, transitions guarded by `@Version`; illegal transitions rejected.",
           "**Idempotency**: reserve key (INSERT) -> call PSP with OUR idempotency key -> persist outcome + response in one tx; replays return the stored response; same key + different body = 422.",
           "**Timeouts / unknown outcome**: a PSP timeout leaves the payment `PENDING_UNKNOWN`; a reconciler queries the PSP by our reference and resolves it. Never auto-decline or auto-retry with a new key.",
           "**Smart routing**: per-BIN/currency/cost rules plus health (circuit breaker per PSP); failover only for errors that guarantee no authorisation happened (connect failures), not for timeouts.",
           "**Webhooks**: outbox -> Kafka -> delivery service with retries and signatures (design 10)."],
 evalu=["Availability: stateless API x3 AZs; DB with synchronous standby; PSP outage handled by routing to a secondary acquirer.",
        "Consistency: strong within a payment (row + version); eventual towards ledger/analytics via outbox.",
        "Bottleneck: hot merchants (one marketplace = 30 % of volume) -> partition by merchant, connection pool per shard.",
        "Security: tokenisation keeps the main platform out of PCI scope; mTLS to PSPs; secrets in Vault."],
 distinct="The **unknown-outcome** handling: timeouts are the dangerous case in payments; the design never converts an unknown into a success or a failure without asking the PSP (status inquiry + reconciliation file).",
 nodes=[("m","Merchant","40",250,"client"),("gw","API gateway\\nauth, rate limit",230,250,"edge"),("api","Payment API",420,150,"svc"),("orc","Orchestrator\\nstate machine",420,330,"svc"),
        ("db","PostgreSQL\\npayments + outbox",620,430,"data"),("router","PSP router\\n+ breakers",620,250,"svc"),("psp1","Acquirer A",800,180,"ext"),("psp2","Acquirer B",800,320,"ext"),
        ("vault","Card vault\\n(PCI)",620,80,"data"),("k","Kafka",230,430,"stream"),("hook","Webhook\\ndelivery",40,430,"svc")],
 edges=[("m","gw","HTTPS"),("gw","api",""),("api","vault","tokenise"),("api","orc",""),("orc","router",""),("router","psp1","primary"),("router","psp2","failover"),("orc","db","tx"),("db","k","outbox relay"),("k","hook",""),("hook","m","signed webhook")])

design(n="02", slug="digital-wallet", title="Digital wallet and P2P transfers",
 cap=(20_000_000, 6, 800, 10, 3), lat=0.15,
 req=["Users hold balances in several currencies, top up by card/bank, send P2P transfers, withdraw to bank.",
      "Balances never negative; every movement double-entry; regulatory limits (KYC tiers) per user.",
      "NFR: P2P transfer p99 < 300 ms, 99.95 % availability, no lost or duplicated money ever, full audit trail for 10 years."],
 storage=["`wallet_accounts(id, user_id, currency, balance, version)` - cached balance",
          "`journal_entries(id, idempotency_key UNIQUE, type, created_at)` + `postings(journal_id, account_id, direction, amount)`",
          "`limits_usage(user_id, period, amount)` for KYC tier enforcement",
          "Sharded by `user_id` (both legs of a P2P transfer may live on different shards)."],
 hld="Mobile app -> API gateway -> Wallet API -> Ledger service (double-entry, module 07). Same-shard transfers are one local transaction; cross-shard transfers run as a saga with a holding (suspense) account. Top-ups/withdrawals go through the payments gateway (design 01).",
 api=["`POST /v1/transfers` {from_wallet, to_user, amount, currency} (Idempotency-Key)",
      "`GET /v1/wallets/{id}` ; `GET /v1/wallets/{id}/transactions?cursor=`",
      "`POST /v1/topups` ; `POST /v1/withdrawals` (async, status via push)"],
 detailed=["**Same shard**: lock both accounts in id order (`SELECT ... FOR UPDATE`), post the balanced journal, update cached balances, outbox event - one transaction.",
           "**Cross shard saga**: (1) debit sender into `SUSPENSE` on shard A, (2) credit receiver from `SUSPENSE` on shard B, (3) close. Each step idempotent with the transfer id; compensation re-credits the sender. Suspense balance must be zero at rest: monitored.",
           "**Hot accounts** (a merchant receiving thousands of P2P payments/s): split into N sub-accounts and sum for reads, or batch credits.",
           "**Limits**: check-and-increment atomically (`UPDATE limits_usage SET amount = amount + ? WHERE amount + ? <= limit`).",
           "**Reads**: transaction history from a CQRS read model (Kafka -> Elasticsearch/Cassandra) so the ledger DB only serves writes."],
 evalu=["Consistency: strong per shard; cross-shard transfers eventually consistent (seconds) but never lose money thanks to suspense + reconciliation.",
        "Availability: shard failure affects only its users; read model can lag without blocking transfers.",
        "Fraud: velocity rules (design 03) inline before posting.",
        "Scale: 20 M transfers/day fits one large PostgreSQL; sharding gives headroom and blast-radius isolation."],
 distinct="The **suspense-account saga** for cross-shard P2P: it keeps double-entry invariants per shard and makes in-flight money visible and reconcilable at any moment.",
 nodes=[("app","Mobile app","40",250,"client"),("gw","API gateway",220,250,"edge"),("api","Wallet API",400,250,"svc"),("led","Ledger service\\n(double-entry)",590,170,"svc"),
        ("sa","Shard A\\nPostgreSQL",790,90,"data"),("sb","Shard B\\nPostgreSQL",790,250,"data"),("saga","Transfer saga\\n+ suspense",590,350,"svc"),("k","Kafka",790,410,"stream"),
        ("rm","History read\\nmodel",590,470,"data"),("fraud","Fraud scoring",400,90,"svc")],
 edges=[("app","gw",""),("gw","api",""),("api","fraud","score"),("api","led","same shard"),("api","saga","cross shard"),("led","sa",""),("led","sb",""),("saga","led","steps"),("sb","k","outbox"),("k","rm","project")])

design(n="03", slug="fraud-detection", title="Real-time fraud detection",
 cap=(80_000_000, 4, 2000, 2, 3), lat=0.05,
 req=["Score every card authorisation and P2P transfer inline: APPROVE / REVIEW / DECLINE within 50 ms p99.",
      "Rules (velocity, geo, device) + ML model; analysts adjust rules without deploys; case management for REVIEW.",
      "Feedback loop: chargebacks and analyst decisions label data for retraining; explainability for regulators."],
 storage=["Online feature store (Redis/Aerospike): counters per card/device/IP over sliding windows",
          "`decisions(txn_id, score, reasons[], model_version, rules_version, decided_at)` append-only",
          "Offline store (S3/Parquet) with point-in-time-correct features for training",
          "`rules(id, version, expression, action, active_from)` versioned"],
 hld="Payment flow calls the Scoring API synchronously. Scoring reads precomputed features from the online store, evaluates rules and the model, returns a decision with reasons. Events stream through Kafka into a stream processor (Flink/Kafka Streams) that updates features; decisions and outcomes land in the warehouse for training.",
 api=["`POST /v1/score` {txn_id, card_token, amount, merchant, device, ip, geo} -> {decision, score, reasons}",
      "`POST /v1/labels` {txn_id, label: fraud|legit, source: chargeback|analyst}",
      "`PUT /v1/rules/{id}` (four-eyes approval, staged rollout in shadow mode)"],
 detailed=["**Latency budget** 50 ms: feature fetch (multi-get, 5 ms) + rules (2 ms) + model (10 ms, in-process, e.g. XGBoost/ONNX) + overhead.",
           "**Fail-open vs fail-closed**: if scoring times out, low-value transactions fail open (approve + async review), high-value fail closed. Decided per risk appetite, configured per segment.",
           "**Features**: sliding counts and sums (1 min/1 h/24 h) per card, device, IP, merchant; distinct-merchants-per-card; distance from last location. Updated by the stream processor, with the current event also added inline to avoid lag blind spots.",
           "**Shadow mode**: new rules/models score live traffic without acting; compare precision/recall before promotion.",
           "**Explainability**: return top reasons (rule ids, SHAP contributions) stored with the decision."],
 evalu=["False positives cost revenue and customers; false negatives cost chargebacks: tune thresholds on expected-cost, not accuracy.",
        "Training/serving skew prevented by the same feature definitions online and offline (feature store).",
        "Hot keys (a compromised BIN) handled by sharded counters.",
        "Availability: scoring cluster x3 AZs; stale features acceptable for seconds."],
 distinct="**Point-in-time correct features**: training uses feature values as they were at decision time, otherwise the model learns from the future and collapses in production.",
 nodes=[("pay","Payment flow","40",250,"client"),("sc","Scoring API\\nrules + model",250,250,"svc"),("fs","Online features\\n(Redis)",470,140,"data"),("k","Kafka events",250,430,"stream"),
        ("sp","Stream processor\\n(feature updates)",470,430,"svc"),("dw","Warehouse\\n(training data)",700,430,"data"),("train","Model training",700,250,"svc"),("reg","Model + rule\\nregistry",470,250,"data"),
        ("case","Case mgmt\\n(analysts)",700,90,"svc")],
 edges=[("pay","sc","score"),("sc","fs","read"),("sc","reg","load"),("sc","k","decision"),("pay","k","events"),("k","sp",""),("sp","fs","update"),("k","dw",""),("dw","train",""),("train","reg","publish"),("sc","case","REVIEW")])

design(n="04", slug="ledger", title="Double-entry ledger service",
 cap=(200_000_000, 3, 400, 10, 3), lat=0.02,
 req=["Single source of truth for balances across products: every movement is a balanced journal of postings.",
      "Immutable history, reversals instead of updates, point-in-time balances, idempotent posting API.",
      "NFR: 10k postings/s sustained, read balance p99 < 20 ms, zero tolerance for imbalance; 10-year retention."],
 storage=["`accounts(id, type, currency, normal_side, balance, version)`",
          "`journals(id, idempotency_key UNIQUE, effective_at, recorded_at, description)`",
          "`postings(journal_id, account_id, direction, amount)` partitioned by month, append-only (no UPDATE/DELETE grants)",
          "`balance_snapshots(account_id, as_of, balance)` daily for fast historical queries"],
 hld="Ledger API validates and posts journals inside one DB transaction (lock touched accounts in id order, check balanced, write postings, update cached balances). An outbox publishes `journal.posted`. Read replicas and a balance cache serve queries. Nightly reconciliation proves cached balances = sum of postings and trial balance = 0.",
 api=["`POST /v1/journals` {idempotency_key, effective_at, postings[{account, direction, amount}]}",
      "`GET /v1/accounts/{id}/balance?as_of=` ; `GET /v1/accounts/{id}/postings?cursor=`",
      "`POST /v1/journals/{id}/reverse`"],
 detailed=["**Invariant enforcement**: sum(debits) = sum(credits) per journal checked in code AND by a deferred constraint trigger; overdraft checks for liability accounts under row lock.",
           "**Hot accounts** (fees revenue, settlement): writes to N sub-accounts chosen by hash of journal id; balance = sum of sub-accounts; or async batch posting for non-customer accounts.",
           "**Bitemporal**: effective_at (business time) vs recorded_at (system time) so backdated corrections never change issued statements (module 19 P13).",
           "**Throughput**: batch multiple journals per transaction from a queue for internal flows; keep transactions short; partitioned postings table for vacuum/archival.",
           "**Tamper evidence**: hash-chain journals per day; anchor daily root hash externally."],
 evalu=["Correctness over availability: if the DB is unavailable, posting stops (CP); upstream services queue via outbox.",
        "Scale-out: shard by account owner when one cluster saturates; cross-shard journals via suspense accounts (design 02).",
        "Reads isolated on replicas with lag monitoring; balance reads that gate money movement go to the primary.",
        "Auditability: every number explainable by postings."],
 distinct="**Sub-account striping for hot accounts**: removes row-lock contention on a few platform accounts that touch every transaction, without giving up double-entry.",
 nodes=[("prod","Product services","40",250,"client"),("api","Ledger API\\n(validate, post)",250,250,"svc"),("pg","PostgreSQL primary\\njournals, postings",480,250,"data"),("rep","Read replicas",700,140,"data"),
        ("cache","Balance cache",700,250,"data"),("out","Outbox -> Kafka",480,430,"stream"),("rec","Reconciliation\\njob",700,430,"svc"),("arch","Archive\\n(Parquet)",250,430,"data")],
 edges=[("prod","api","journals"),("api","pg","1 tx"),("pg","rep","stream repl."),("api","cache","read"),("pg","out",""),("rec","pg","verify"),("pg","arch","monthly")])

design(n="05", slug="settlement", title="Merchant settlement and payouts",
 cap=(30_000_000, 2, 600, 7, 3), lat=1.0,
 req=["Daily, compute what each of 2 M merchants is owed: captured payments - refunds - chargebacks - fees, per currency.",
      "Net positions, pay out by bank transfer before the cut-off, reconcile against acquirer settlement files.",
      "NFR: batch completes in < 2 h, exactly-once payouts, reproducible statements, holds/reserves for risky merchants."],
 storage=["`settlement_items(merchant_id, settlement_date, type, amount, currency, source_id UNIQUE)`",
          "`settlement_batches(id, date, status, totals, checksum)`",
          "`payouts(id, merchant_id, batch_id, amount, currency, bank_ref, status, idempotency_key UNIQUE)`",
          "`reserves(merchant_id, percent, release_after_days)`"],
 hld="Events from payments/refunds/disputes flow into settlement items (idempotent on source id). At cut-off, a partitioned batch job aggregates per merchant and currency, applies fees and reserves, writes the batch with control totals, generates payout instructions (ISO 20022 pain.001 files or API) and posts the ledger journals. Incoming acquirer files are reconciled against expected amounts.",
 api=["`GET /v1/merchants/{id}/settlements?date=` (statement with line items)",
      "`POST /v1/settlement-batches/{date}/run` (idempotent; re-running yields the same batch)",
      "Bank file exchange via SFTP / host-to-host with checksums and acknowledgements"],
 detailed=["**Cut-off semantics**: item belongs to the batch of its captured_at in the merchant's settlement timezone; late events roll to the next batch, never mutate a closed one.",
           "**Exactly-once payouts**: payout idempotency key = merchant + batch; bank file includes the key as end-to-end id; bank rejections create reversal journals and requeue.",
           "**Partitioning**: batch split by merchant id range across workers (SKIP LOCKED work queue, module 06); each partition idempotent so failures restart only that slice.",
           "**Control totals**: count and sum per currency at every stage (items -> batch -> file -> bank ack) to catch silent loss.",
           "**Negative balances** (refunds > sales): carry forward or debit the merchant's bank account per contract."],
 evalu=["Throughput: 30 M items/day aggregated in SQL (GROUP BY merchant, currency) per partition: minutes, not hours.",
        "Correctness: double-entry journals for every payout; daily three-way reconciliation (our ledger, acquirer file, bank statement).",
        "Operational risk: batch re-runs are safe; manual adjustments are journals with approvals.",
        "Liquidity: netting reduces transfers; payout timing aligned with acquirer funding."],
 distinct="**Control totals at every hop**: count+sum checkpoints turn 'did we pay everyone exactly once?' into a mechanical assertion instead of an investigation.",
 nodes=[("ev","Payment / refund\\n/ dispute events","40",160,"stream"),("ing","Settlement\\ningestion",240,160,"svc"),("items","Settlement items\\nDB",440,160,"data"),("batch","Batch job\\n(partitioned)",440,330,"svc"),
        ("led","Ledger",640,430,"svc"),("pay","Payout service",640,250,"svc"),("bank","Bank\\n(pain.001 / API)",820,250,"ext"),("acq","Acquirer\\nsettlement file",820,90,"ext"),("rec","Reconciliation",640,90,"svc"),("stmt","Merchant\\nstatements",240,330,"client")],
 edges=[("ev","ing",""),("ing","items","idempotent"),("batch","items","aggregate"),("batch","led","journals"),("batch","pay","instructions"),("pay","bank","files"),("acq","rec",""),("rec","items","match"),("batch","stmt","")])

design(n="06", slug="fx-pricing", title="FX rate and quote service",
 cap=(10_000_000, 8, 300, 5, 3), lat=0.01,
 req=["Stream market rates from several liquidity providers, publish customer rates with spreads per segment.",
      "Quote-and-lock: a customer gets a rate valid for 30 s and the conversion executes at exactly that rate.",
      "NFR: quote p99 < 10 ms, stale rates never served (> 2 s old), every executed rate auditable to its source tick."],
 storage=["In-memory latest tick per pair (replicated), `ticks` to a time-series store",
          "`quotes(id, pair, side, rate, spread_bps, expires_at, source_tick_id, customer_segment)`",
          "`conversions(id, quote_id UNIQUE, amount_from, amount_to, executed_at)`",
          "`spread_config(segment, pair, bps, effective_from)` versioned"],
 hld="Provider adapters normalise ticks onto Kafka; the rate engine keeps the best bid/ask per pair, sanity-checks (staleness, jumps vs other providers), computes cross rates and applies segment spreads. The Quote API issues signed short-lived quotes stored in Redis + DB; conversions consume a quote exactly once and post ledger journals; treasury hedges the net exposure.",
 api=["`POST /v1/quotes` {sell: EUR, buy: USD, amount} -> {quote_id, rate, expires_at}",
      "`POST /v1/conversions` {quote_id} (idempotent; 409 if expired or used)",
      "`GET /v1/rates/{pair}` (indicative only)"],
 detailed=["**Staleness and sanity**: reject ticks older than 2 s or moving > X bps from the median of other providers; if all sources stale, stop quoting (fail closed) rather than serve old prices.",
           "**Precision**: rates as BigDecimal with 6-8 dp, amounts rounded once in the target currency with a documented rounding mode; cross rates computed, never rounded mid-way (module 19 P02).",
           "**Quote consumption**: `UPDATE quotes SET used = true WHERE id = ? AND used = false AND expires_at > now()` = atomic single-use.",
           "**Arbitrage self-check**: run cycle detection on the published rate grid before publishing (module 19 P12).",
           "**Exposure**: every conversion updates a per-currency position; treasury hedges when thresholds are crossed."],
 evalu=["Latency: everything on the quote path is in memory; DB write of the quote is async-safe because execution re-validates against the DB/Redis record.",
        "Risk: market moves during the 30 s lock are priced into the spread; volatile periods shorten lock windows automatically.",
        "Availability: rate engine active-active; quotes signed so any node can validate.",
        "Audit: executed conversion -> quote -> source tick -> provider."],
 distinct="**Fail closed on stale prices**: a pricing system that keeps serving the last known rate during a provider outage is a free option for arbitrageurs.",
 nodes=[("lp1","Liquidity\\nprovider 1","40",90,"ext"),("lp2","Liquidity\\nprovider 2","40",250,"ext"),("ad","Provider adapters",230,170,"svc"),("k","Kafka ticks",420,170,"stream"),
        ("eng","Rate engine\\nsanity, spreads",610,170,"svc"),("q","Quote API",610,350,"svc"),("cli","Customer apps",420,350,"client"),("redis","Quotes\\n(Redis + DB)",800,350,"data"),
        ("led","Ledger",800,470,"svc"),("tre","Treasury\\nhedging",800,170,"svc")],
 edges=[("lp1","ad",""),("lp2","ad",""),("ad","k",""),("k","eng",""),("eng","q","rates"),("cli","q","quote / convert"),("q","redis","lock"),("q","led","journal"),("q","tre","exposure")])

design(n="07", slug="distributed-locking", title="Account-level concurrency control (locking at scale)",
 cap=(100_000_000, 5, 200, 1, 3), lat=0.005,
 req=["Serialise conflicting operations on the same account (withdrawals, card holds, transfers) across hundreds of service instances.",
      "No double spend even under retries, GC pauses and network partitions; no global lock bottleneck.",
      "NFR: lock acquisition p99 < 5 ms, uncontended operations unaffected, automatic recovery from crashed holders."],
 storage=["Option A: DB row locks / optimistic versions on the account row (preferred when the account lives in one DB)",
          "Option B: lease table / etcd / Redis keys `lock:{account}` with owner + TTL + **fencing token**",
          "Resource side: `accounts.last_fence` column; writes conditional on `fence > last_fence`"],
 hld="Prefer **single-writer partitioning**: route all commands for an account to one partition (Kafka key = account id) consumed by one instance at a time - no locks at all, ordered processing. Where synchronous APIs need exclusivity, use DB row locks in id order or optimistic versions. A distributed lock service is a last resort and always paired with fencing tokens checked by the datastore.",
 api=["Internal: `acquire(account, ttl) -> fence`, `renew`, `release` (owner-checked)",
      "Command bus: `account.commands` topic keyed by account id",
      "Datastore contract: `UPDATE accounts SET ..., last_fence = :fence WHERE id = :id AND last_fence < :fence`"],
 detailed=["**Why fencing**: a holder paused beyond its TTL wakes up believing it owns the lock; only the resource can reject its stale writes (module 11).",
           "**Lock ordering** for multi-account operations prevents deadlocks; `NOWAIT`/`SKIP LOCKED` for queue-like workloads (module 06).",
           "**Hot accounts**: lock contention on a few accounts (exchange omnibus, fee accounts) -> sub-account striping or batching (design 04).",
           "**Partition rebalancing**: during a Kafka rebalance two consumers may briefly process the same key; idempotent handlers + fencing via generation id/epoch make it safe.",
           "**Leases over locks** for leaders (relay, schedulers): heartbeat + monotonic epoch (module 11 LeaseLeaderElector)."],
 evalu=["Single-writer partitioning scales linearly with partitions and removes lock latency, at the cost of async APIs.",
        "DB locks are simplest and correct when data lives in one database; contention is visible in `pg_locks`.",
        "Redis locks are efficiency locks (avoid duplicate work), not correctness guarantees, unless fenced.",
        "Failure: crashed holder -> TTL expiry; partitioned holder -> fenced out."],
 distinct="The decision ladder **partition > database lock > fenced distributed lock**: most 'distributed locking' problems disappear when ownership of the data is partitioned.",
 nodes=[("api","Service instances\\n(x N)","40",250,"svc"),("k","Commands topic\\nkey = account",250,120,"stream"),("w","Single writer\\nper partition",470,120,"svc"),("db","Accounts DB\\nrow locks + fence",690,250,"data"),
        ("ls","Lock / lease service\\n(etcd, DB, Redis)",470,380,"data"),("z","Paused zombie\\nholder",250,380,"svc")],
 edges=[("api","k","async"),("k","w","ordered"),("w","db","version / fence"),("api","db","sync: FOR UPDATE"),("api","ls","acquire -> fence"),("z","db","stale fence rejected")])

design(n="08", slug="reconciliation", title="Reconciliation platform",
 cap=(60_000_000, 3, 500, 7, 3), lat=2.0,
 req=["Continuously reconcile internal records (ledger, payments) with external sources (PSP reports, bank statements, card network files).",
      "Match 1:1, 1:N and N:1 with tolerances; classify breaks; route exceptions to operations with SLAs.",
      "NFR: 99.9 % auto-match, daily close by 08:00, every break traceable, rules versioned and auditable."],
 storage=["`recon_records(source, external_id, amount, currency, value_date, reference, raw, ingested_at)` normalised",
          "`matches(id, rule_version, left_ids[], right_ids[], status, matched_at)`",
          "`breaks(id, type, age, owner, sla_due, resolution, journal_id)`",
          "Raw files archived immutable (S3 Object Lock) with checksums"],
 hld="Connectors fetch files/APIs (SFTP, camt.053, PSP settlement reports), parse and normalise into a common record format with idempotent ingestion. A matching engine runs rule cascades (exact reference -> amount+date window -> aggregate matching), partitioned by currency and date. Unmatched items become breaks in a case tool; resolutions produce adjusting journals.",
 api=["`POST /v1/sources/{id}/files` (upload/ingest, idempotent by file hash)",
      "`GET /v1/breaks?status=open&age>2d` ; `POST /v1/breaks/{id}/resolve` {reason, journal}",
      "`PUT /v1/rules` (versioned, dry-run against yesterday before activation)"],
 detailed=["**Cascade** (module 19 P09): exact ref+amount; ref with amount difference = break type FEE/FX; amount+date tolerance; aggregation (one bank credit = sum of 500 card payouts for that day/merchant).",
           "**Aggregation matching**: group candidates by (counterparty, value date, currency) and match sums; subset-sum is NP-hard, so restrict search with business keys.",
           "**Idempotent ingestion**: file hash + line number as natural key; re-delivered files are no-ops.",
           "**Ageing & SLAs**: breaks escalate by age and amount; aged breaks trigger provisions in finance.",
           "**Rule changes** are tested in dry-run mode against a historical day and diffed before going live."],
 evalu=["Batch + streaming: intraday matching on arriving data, end-of-day full pass for completeness.",
        "Scalability: partition by currency/date/counterparty; hash joins in a distributed engine (Spark/Flink) for very large days.",
        "Controls: four-eyes on manual matches, immutable raw files, full lineage from break to journal.",
        "Metrics: auto-match rate, break count/value by age, time to resolve."],
 distinct="**Aggregate (N:1) matching with business-key bucketing**: turns an NP-hard subset-sum into a tractable hash join, which is where most real-world unmatched volume hides.",
 nodes=[("src1","PSP reports","40",90,"ext"),("src2","Bank statements\\n(camt.053)","40",250,"ext"),("src3","Internal ledger","40",410,"svc"),("con","Connectors\\nparse, normalise",250,250,"svc"),
        ("st","Normalised\\nrecords",460,250,"data"),("me","Matching engine\\nrule cascade",660,160,"svc"),("br","Breaks / cases",660,350,"data"),("ops","Operations UI",840,350,"client"),("led","Ledger\\nadjustments",840,160,"svc"),("arc","Raw archive\\n(WORM)",250,430,"data")],
 edges=[("src1","con",""),("src2","con",""),("src3","con",""),("con","st","idempotent"),("con","arc",""),("st","me",""),("me","br","unmatched"),("ops","br","resolve"),("br","led","journal"),("me","st","matches")])

design(n="09", slug="card-authorization", title="Card issuing: authorisation processing",
 cap=(40_000_000, 6, 1200, 7, 3), lat=0.08,
 req=["As a card issuer, answer ISO 8583 authorisation requests from the card network within 100 ms.",
      "Place holds on available balance, handle incremental auths, reversals, clearing (presentment) days later, and stand-in when systems degrade.",
      "NFR: 99.999 % availability for auth (the network declines on timeout), exact balance holds, PCI DSS, full audit."],
 storage=["`card_accounts(id, available, ledger_balance, version)` - available = ledger - holds",
          "`authorizations(id, card_id, network_ref UNIQUE, amount, currency, mcc, status, expires_at)`",
          "`clearing_records(network_ref, amount, cleared_at)` from daily network files",
          "Card controls/limits cached in memory; PAN only in the HSM-backed vault (tokens elsewhere)"],
 hld="Network gateway (ISO 8583 over TCP, HSM for PIN/cryptogram checks) -> Auth engine: validate card, controls, fraud score (design 03), then atomically reserve available balance and record the hold. Clearing files later convert holds into ledger postings (amount may differ: tips, FX). Expired holds release automatically. Stand-in processing approves low-risk auths under limits when the core is down and replays later.",
 api=["Network: 0100/0110 authorisation, 0400/0410 reversal, 0120 advice (stand-in), incremental auths",
      "Internal: `POST /v1/holds`, `POST /v1/holds/{id}/release`, `POST /v1/clearing/files`",
      "Cardholder app: real-time push of auth decisions and controls (freeze card, MCC blocks)"],
 detailed=["**Atomic hold**: `UPDATE card_accounts SET available = available - :amt WHERE id = :id AND available >= :amt` (no read-modify-write race); hold row inserted in the same tx; idempotent on network_ref.",
           "**Clearing mismatch**: cleared amount differs from auth (restaurant tip +20 %, FX): post the cleared amount, release the hold, tolerate up to the scheme's limits; force-posts without auth are allowed by scheme rules.",
           "**Stand-in (STIP)**: if the core misses the 80 ms budget, an edge cache with per-card offline limits answers; advices (0120) reconcile later. Better a bounded risk than a network decline.",
           "**Hold expiry**: scheduled release after 7-30 days by MCC (hotels/car rental longer).",
           "**Latency**: in-memory card/controls cache, single DB round-trip for the hold, fraud score with strict timeout and fail-open rules for low amounts."],
 evalu=["Availability is revenue: active-active across regions with card partitioning; the network itself retries to an alternate endpoint.",
        "Consistency: holds strongly consistent per card (single partition owner); ledger eventually consistent after clearing.",
        "Risk: stand-in limits cap exposure; velocity rules at the edge.",
        "Compliance: HSM for keys, tokenised PANs, segmented PCI zone."],
 distinct="**Two-phase money (hold then clear)** with amounts that legitimately differ between phases, plus stand-in processing: the defining shape of card issuing.",
 nodes=[("net","Card network\\n(Visa / MC)","40",250,"ext"),("ngw","Network gateway\\nISO 8583 + HSM",240,250,"edge"),("auth","Auth engine",440,250,"svc"),("fr","Fraud scoring",440,90,"svc"),
        ("db","Card accounts\\n+ holds",650,250,"data"),("stip","Stand-in\\n(edge limits)",240,90,"svc"),("clr","Clearing\\nprocessor",650,430,"svc"),("files","Network\\nclearing files",440,430,"ext"),("led","Ledger",840,430,"svc"),("push","Cardholder push",840,250,"client")],
 edges=[("net","ngw","0100"),("ngw","auth",""),("ngw","stip","timeout"),("auth","fr","score"),("auth","db","atomic hold"),("auth","push",""),("files","clr",""),("clr","db","release hold"),("clr","led","post")])

design(n="10", slug="webhook-delivery", title="Webhook delivery platform",
 cap=(150_000_000, 4, 2000, 1, 3), lat=0.5,
 req=["Deliver signed event notifications to ~500k merchant endpoints at least once, in order per object where required.",
      "Retries with backoff for up to 3 days, per-endpoint isolation (one slow merchant must not delay others), replay from the dashboard.",
      "NFR: p95 delivery < 5 s for healthy endpoints, no event lost, endpoint secrets rotatable, full delivery logs for 30 days."],
 storage=["`events(id, merchant_id, type, object_id, payload, created_at)` (from outboxes)",
          "`deliveries(event_id, endpoint_id, attempt, status, http_status, latency_ms, next_attempt_at)`",
          "`endpoints(id, merchant_id, url, secrets[], status, disabled_reason)`",
          "Per-endpoint queues (Kafka topic partitions keyed by endpoint id, or Redis streams)"],
 hld="Domain services write events via outbox -> Kafka. The fan-out service resolves subscribed endpoints and enqueues per-endpoint work keyed by endpoint id. Delivery workers sign (HMAC, timestamped) and POST with tight timeouts; failures go to a delay queue with exponential backoff and jitter; endpoints failing for days are auto-disabled with notification. Merchants verify signatures and dedupe by event id (module 19 P03).",
 api=["Merchant config: `POST /v1/webhook-endpoints` {url, events[]} -> {id, secret}",
      "`POST /v1/events/{id}/redeliver` ; `GET /v1/webhook-endpoints/{id}/deliveries`",
      "Payload: {id, type, created, data} + headers `Signature: t=...,v1=...`"],
 detailed=["**Isolation**: per-endpoint concurrency limits and circuit breakers; a dead endpoint only grows its own backlog.",
           "**Ordering**: deliver in order per object id when the merchant opts in (serialise per endpoint+object); otherwise parallel and rely on `created` + idempotent consumers.",
           "**Retry policy**: 0, 1m, 5m, 30m, 2h, 6h, 12h, 24h ... up to 3 days, jittered; 410 Gone disables immediately; 2xx only counts as success.",
           "**Security**: HMAC-SHA256 with timestamp (replay window), dual secrets during rotation, SSRF protection (no private IP ranges, DNS rebinding checks), egress via fixed IPs merchants can allow-list.",
           "**Thin events option**: send only ids and let merchants fetch the object: smaller payloads, always-fresh data, fewer PII concerns."],
 evalu=["At-least-once by design; exactly-once effect is the merchant's job (event id dedup), documented loudly.",
        "Throughput: 150 M deliveries/day ~ 7k/s at peak, horizontally scaled workers; HTTP connection pooling per host.",
        "Observability: per-endpoint success rate, latency, backlog age; merchant-facing delivery logs.",
        "Cost control: payload size limits, backlog caps per endpoint."],
 distinct="**Per-endpoint isolation** (keyed queues + concurrency caps + breakers): the property that prevents one slow merchant from turning into a platform-wide delivery outage.",
 nodes=[("dom","Domain services\\n(outbox)","40",250,"svc"),("k","Kafka events",240,250,"stream"),("fan","Fan-out\\n(subscriptions)",440,250,"svc"),("q","Per-endpoint\\nqueues",640,250,"stream"),
        ("w","Delivery workers\\nsign, POST",640,90,"svc"),("delay","Delay queue\\n(backoff)",640,430,"stream"),("m","Merchant\\nendpoints",850,90,"client"),("log","Delivery log\\nDB",850,250,"data"),("dash","Dashboard\\nreplay",440,430,"client")],
 edges=[("dom","k",""),("k","fan",""),("fan","q","key = endpoint"),("q","w",""),("w","m","HTTPS + HMAC"),("w","log",""),("w","delay","failure"),("delay","q","retry"),("dash","fan","redeliver")])

index_rows = []
for d in designs:
    daily, peak, rb, yrs, rep = d["cap"]
    avg, pk, st, wr = est(daily, peak, rb, yrs, rep)
    conc = math.ceil(pk * d["lat"])
    svg(f'{d["n"]}-{d["slug"]}', d["title"], d["nodes"], d["edges"])
    md = [f'# {d["n"]}. {d["title"]}', "",
          f'<!-- capacity: daily={daily} peakFactor={peak} recordBytes={rb} years={yrs} replication={rep} latency={d["lat"]} -->', "",
          f'![{d["title"]}](../diagrams/{d["n"]}-{d["slug"]}.svg)', "",
          "Structured with **RESHADED**: Requirements, Estimation, Storage, High-level design, APIs, Detailed design, Evaluation, Distinctive component.", "",
          "## R - Requirements", ""] + [f"- {r}" for r in d["req"]] + ["",
          "## E - Estimation", "",
          "| Metric | Value | How |", "|---|---|---|",
          f"| Daily events | {daily:,} | given |",
          f"| Average TPS | {avg:,} | daily / 86,400 |",
          f"| Peak TPS | {pk:,} | average x {peak:g} (peak factor) |",
          f"| Record size | {rb:,} bytes | row + indexes + event copy |",
          f"| Peak write bandwidth | {wr} MB/s | peak TPS x record size |",
          f"| Storage | {st} TB | daily x size x 365 x {yrs} years x {rep} replicas |",
          f"| In-flight requests at peak | {conc:,} | Little's law: peak TPS x {d['lat']:g} s latency |", "",
          "## S - Storage schema", ""] + [f"- {s}" for s in d["storage"]] + ["",
          "## H - High-level design", "", d["hld"], "",
          "## A - APIs", ""] + [f"- {a}" for a in d["api"]] + ["",
          "## D - Detailed design", ""] + [f"- {x}" for x in d["detailed"]] + ["",
          "## E - Evaluation", ""] + [f"- {x}" for x in d["evalu"]] + ["",
          "## D - Distinctive component", "", d["distinct"], ""]
    open(os.path.join(D, f'{d["n"]}-{d["slug"]}.md'), "w").write("\n".join(md))
    index_rows.append(f'| {d["n"]} | [{d["title"]}](designs/{d["n"]}-{d["slug"]}.md) | {pk:,} | {st} TB | {headline(d["distinct"])} |')

readme = ["# 21 System design: ten RESHADED fintech designs", "",
 "**Run:** `mvn -q test -pl 21-system-design` (validates every document and diagram, and recomputes every estimate)", "",
 "**Study order (dependency-numbered packages, stages, checkpoints):** [STUDY-ORDER.md](STUDY-ORDER.md) · **Misconceptions and advanced topics:** [MISCONCEPTIONS.md](MISCONCEPTIONS.md) · **Deep-dive study guide:** [INTERVIEW-GUIDE.md](INTERVIEW-GUIDE.md) (concepts, code map, pitfalls, graded interview Q&A, drills).", "",
 "**Edit:** change the content in `generate_designs.py`, then `python3 21-system-design/generate_designs.py 21-system-design` regenerates `designs/`, `diagrams/` and this README.", "",
 "Each design follows **RESHADED** (Requirements, Estimation, Storage schema, High-level design, APIs, Detailed design, Evaluation, Distinctive component) and has an SVG architecture diagram in `diagrams/`. Estimates come from `CapacityEstimator`, and `DesignDocsTest` fails if a document's numbers drift from the formula.", "",
 "| # | Design | Peak TPS | Storage | Distinctive component |", "|---|---|---|---|---|"] + index_rows + ["",
 "## How to run a 45-minute design interview with RESHADED", "",
 "| Minutes | Step | Output |", "|---|---|---|",
 "| 0-5 | Requirements | functional list, NFRs (availability, latency, consistency, compliance), explicit non-goals |",
 "| 5-10 | Estimation | TPS (avg/peak), storage, bandwidth, in-flight requests (Little's law) |",
 "| 10-15 | Storage + APIs | core tables/keys, idempotency keys, the 3-5 endpoints |",
 "| 15-25 | High-level design | boxes and arrows, sync vs async, system of record |",
 "| 25-38 | Detailed design | the 2-3 hard parts: concurrency, failure modes, idempotency, reconciliation |",
 "| 38-45 | Evaluation | trade-offs, bottlenecks, what breaks first, what you would build next |", "",
 "## Fintech-specific reflexes", "",
 "- Money: integer minor units or `NUMERIC`/`BigDecimal`, explicit rounding, currency on every amount.",
 "- Every mutating API is idempotent; every money movement is double-entry; every change is audited.",
 "- Timeouts produce **unknown** outcomes: resolve by inquiry and reconciliation, never by guessing.",
 "- Prefer consistency (CP) on the money path and eventual consistency for read models and notifications.",
 "- Reconciliation and control totals are part of the design, not an afterthought.",
 "- Compliance shapes architecture: PCI scope reduction (tokenisation), data residency, retention, four-eyes.", ""]
open(os.path.join(root, "README.md"), "w").write("\n".join(readme))
print("generated", len(designs))
