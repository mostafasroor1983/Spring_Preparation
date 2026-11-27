/**
 * <b>04 Multi-tenancy with @TenantId</b> (08-data-scaling, stage: Write scaling).
 *
 * <p>Introduces: discriminator tenancy, fail-closed resolver, em.find() gap.</p>
 * <p>Builds on (code): none. Builds on (concept): p03_sharding (tenant id as a partition key).</p>
 * <p>Used by: none.</p>
 * <p>Checkpoint: tenantsNeverSeeEachOthersRows and missingTenantFailsClosed green.</p>
 *
 * <p>Generated from tools/study-order/curriculum.py by tools/study-order/generate.py. Do not edit by hand. See 08-data-scaling/STUDY-ORDER.md.</p>
 */
package com.fintech.scaling.p04_tenancy;
