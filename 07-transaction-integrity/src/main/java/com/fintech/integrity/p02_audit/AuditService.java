package com.fintech.integrity.p02_audit;

import jakarta.persistence.EntityManager;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;

/**
 * Audit rows join the business transaction (MANDATORY): if the business write rolls back, so does its audit row,
 * and vice versa. Tamper evidence comes from the hash chain, verified by {@link #verifyChain()}.
 *
 * <p>Concurrency: appends are serialised on a single locked {@code audit_chain_head} row, and a unique constraint on
 * {@code prev_hash} makes a fork impossible even for writers that bypass this service. That lock is a deliberate hot
 * spot: fine for moderate throughput; at scale, chain per entity or per shard, or anchor batches externally.</p>
 */
@Service
public class AuditService {

    public static final String GENESIS = "0".repeat(64);

    private final AuditEventRepository repo;
    private final EntityManager em;
    private final Clock clock;
    private final int verifyBatchSize;

    public AuditService(AuditEventRepository repo, EntityManager em, Clock clock,
                        @Value("${fintech.audit.verify-batch-size:500}") int verifyBatchSize) {
        if (verifyBatchSize < 1) throw new IllegalArgumentException("fintech.audit.verify-batch-size must be >= 1");
        this.repo = repo;
        this.em = em;
        this.clock = clock;
        this.verifyBatchSize = verifyBatchSize;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public AuditEvent record(String entityType, String entityId, String action, String actor, String payload) {
        // Lock the chain head for the rest of this (business) transaction: concurrent writers queue here instead of
        // both linking to the same previous hash. The lock is released at commit/rollback, so a rolled-back business
        // write also rolls back its audit row and leaves the head unchanged.
        String prev = (String) em.createNativeQuery("select last_hash from audit_chain_head where id = 1 for update")
                .getSingleResult();
        Instant now = Instant.now(clock);
        String hash = hash(prev, entityType, entityId, action, actor, payload, now);
        AuditEvent saved = repo.save(new AuditEvent(entityType, entityId, action, actor, payload, prev, hash, now));
        em.createNativeQuery("update audit_chain_head set last_hash = ?1 where id = 1").setParameter(1, hash).executeUpdate();
        return saved;
    }

    @Transactional(readOnly = true)
    public Optional<Long> verifyChain() {
        // Keyset pagination + clear(): memory stays O(batch) however long the chain is. Loading the whole table (the
        // previous findAll) keeps every event managed in one persistence context and runs out of heap on a real log.
        String prev = GENESIS;
        long afterId = 0;
        while (true) {
            List<AuditEvent> page = repo.findPageAfter(afterId, Limit.of(verifyBatchSize));
            if (page.isEmpty()) return Optional.empty();
            for (AuditEvent e : page) {
                String expected = hash(prev, e.getEntityType(), e.getEntityId(), e.getAction(), e.getActor(), e.getPayload(), e.getCreatedAt());
                if (!e.getPrevHash().equals(prev) || !e.getHash().equals(expected)) {
                    return Optional.of(e.getId()); // first broken link
                }
                prev = e.getHash();
                afterId = e.getId();
            }
            em.clear();
        }
    }

    @Transactional(readOnly = true)
    public List<AuditEvent> trail(String entityType, String entityId) {
        return repo.findByEntityTypeAndEntityIdOrderByIdAsc(entityType, entityId);
    }

    static String hash(String prev, String type, String id, String action, String actor, String payload, Instant at) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            String material = String.join("|", prev, type, id, action, actor, payload, at.toString());
            return HexFormat.of().formatHex(md.digest(material.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
