/**
 * <b>01 Entities: rich model, @Version, immutable ledger</b> (05-jpa-ledger, stage: Foundations).
 *
 * <p>Introduces: Flyway-owned schema validated by Hibernate, optimistic locking, @Immutable.</p>
 * <p>Builds on (code): none. Builds on (concept): none.</p>
 * <p>Used by: p02_repo, p03_service.</p>
 * <p>Checkpoint: staleVersionUpdateIsRejected and ledgerEntriesAreImmutable green.</p>
 *
 * <p>Generated from tools/study-order/curriculum.py by tools/study-order/generate.py. Do not edit by hand. See 05-jpa-ledger/STUDY-ORDER.md.</p>
 */
package com.fintech.jpa.p01_domain;
