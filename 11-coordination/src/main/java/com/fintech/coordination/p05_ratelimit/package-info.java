/**
 * <b>05 Token-bucket rate limiting</b> (11-coordination, stage: Advanced).
 *
 * <p>Introduces: burst + refill, Redis Lua with server time.</p>
 * <p>Builds on (code): none. Builds on (concept): none.</p>
 * <p>Used by: none.</p>
 * <p>Checkpoint: tokenBucketAllowsBurstThenRefillsAtSteadyRate green; compare token bucket with sliding windows.</p>
 *
 * <p>Generated from tools/study-order/curriculum.py by tools/study-order/generate.py. Do not edit by hand. See 11-coordination/STUDY-ORDER.md.</p>
 */
package com.fintech.coordination.p05_ratelimit;
