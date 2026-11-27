/**
 * <b>02 Read replicas and read-your-writes</b> (08-data-scaling, stage: Read scaling).
 *
 * <p>Introduces: AbstractRoutingDataSource, LazyConnectionDataSourceProxy, replica lag, RYW guard.</p>
 * <p>Builds on (code): none. Builds on (concept): p01_caching (next rung of the read-scaling ladder after caching).</p>
 * <p>Used by: p03_sharding.</p>
 * <p>Checkpoint: readAfterWriteFromReplicaCanBeStaleAndReadYourWritesFixesIt green.</p>
 *
 * <p>Generated from tools/study-order/curriculum.py by tools/study-order/generate.py. Do not edit by hand. See 08-data-scaling/STUDY-ORDER.md.</p>
 */
package com.fintech.scaling.p02_replica;
