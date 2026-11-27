/**
 * <b>03 Sharding and resharding cost</b> (08-data-scaling, stage: Write scaling).
 *
 * <p>Introduces: hash-mod routing, scatter-gather, keys moved on resharding.</p>
 * <p>Builds on (code): none. Builds on (concept): p02_replica (what to try before sharding).</p>
 * <p>Used by: p04_tenancy.</p>
 * <p>Checkpoint: hashModReshardingMovesMostKeys green; pick a shard key for payments.</p>
 *
 * <p>Generated from tools/study-order/curriculum.py by tools/study-order/generate.py. Do not edit by hand. See 08-data-scaling/STUDY-ORDER.md.</p>
 */
package com.fintech.scaling.p03_sharding;
