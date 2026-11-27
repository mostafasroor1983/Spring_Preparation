/**
 * <b>03 Cluster-wide scheduled jobs (ShedLock)</b> (11-coordination, stage: Core).
 *
 * <p>Introduces: @SchedulerLock, lockAtMostFor/lockAtLeastFor, at-most-once per trigger.</p>
 * <p>Builds on (code): none. Builds on (concept): p01_lock (a lock row with TTL); p02_leader (when to prefer a leader instead).</p>
 * <p>Used by: none.</p>
 * <p>Checkpoint: shedLockRunsTheJobOnOnlyOneInstanceAtATime green.</p>
 *
 * <p>Generated from tools/study-order/curriculum.py by tools/study-order/generate.py. Do not edit by hand. See 11-coordination/STUDY-ORDER.md.</p>
 */
package com.fintech.coordination.p03_shedlock;
