/**
 * <b>04 Thread-safe bank transfer (30 min)</b> (20-live-coding, stage: Advanced).
 *
 * <p>Introduces: validation, lock ordering, id reservation before locking, journal, conservation test.</p>
 * <p>Builds on (code): none. Builds on (concept): p01_lru (map-based design under time pressure).</p>
 * <p>Used by: none.</p>
 * <p>Checkpoint: BankTest green in 30 minutes, including oneTransferIdReusedOnDifferentAccountPairsMovesMoneyOnlyOnce.</p>
 *
 * <p>Generated from tools/study-order/curriculum.py by tools/study-order/generate.py. Do not edit by hand. See 20-live-coding/STUDY-ORDER.md.</p>
 */
package com.fintech.livecoding.p04_bank;
