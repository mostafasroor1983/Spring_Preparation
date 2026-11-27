/**
 * <b>01 Distributed locks and fencing tokens</b> (11-coordination, stage: Foundations).
 *
 * <p>Introduces: TTL locks, owner-only release, monotonic fencing tokens, Redis Lua.</p>
 * <p>Builds on (code): none. Builds on (concept): none.</p>
 * <p>Used by: p02_leader, p03_shedlock.</p>
 * <p>Checkpoint: FencedLockTest green; explain why a TTL lock alone cannot guarantee exclusion.</p>
 *
 * <p>Generated from tools/study-order/curriculum.py by tools/study-order/generate.py. Do not edit by hand. See 11-coordination/STUDY-ORDER.md.</p>
 */
package com.fintech.coordination.p01_lock;
