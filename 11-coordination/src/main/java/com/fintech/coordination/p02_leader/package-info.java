/**
 * <b>02 Lease-based leader election</b> (11-coordination, stage: Core).
 *
 * <p>Introduces: lease row, heartbeat, takeover with a higher fence, resign without resetting the fence.</p>
 * <p>Builds on (code): none. Builds on (concept): p01_lock (a lease is a renewable lock and needs the same fencing).</p>
 * <p>Used by: p03_shedlock.</p>
 * <p>Checkpoint: exactlyOneLeaderAndTakeoverAfterLeaseExpiryWithHigherFence green.</p>
 *
 * <p>Generated from tools/study-order/curriculum.py by tools/study-order/generate.py. Do not edit by hand. See 11-coordination/STUDY-ORDER.md.</p>
 */
package com.fintech.coordination.p02_leader;
