/**
 * <b>01 Caching with Caffeine</b> (08-data-scaling, stage: Read scaling).
 *
 * <p>Introduces: cache-aside, write-through, TTL, sync=true stampede protection.</p>
 * <p>Builds on (code): none. Builds on (concept): none.</p>
 * <p>Used by: p02_replica.</p>
 * <p>Checkpoint: cacheAsideHitsMissesTtlAndWriteThrough and syncTrueCollapsesConcurrentMissesIntoOneLoad green.</p>
 *
 * <p>Generated from tools/study-order/curriculum.py by tools/study-order/generate.py. Do not edit by hand. See 08-data-scaling/STUDY-ORDER.md.</p>
 */
package com.fintech.scaling.p01_caching;
