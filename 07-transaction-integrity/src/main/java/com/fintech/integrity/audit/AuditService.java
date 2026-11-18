package com.fintech.integrity.audit;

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
 * <p>Note: hash-chaining serialises writers on the "last row" (a hot spot). Fine for an audit log with moderate
 * throughput; at scale, chain per entity or per shard, or anchor batches externally.</p>
 */
@Service
public class AuditService {

    public static final String GENESIS = "0".repeat(64);

    private final AuditEventRepository repo;
    private final Clock clock;

    public AuditService(AuditEventRepository repo, Clock clock) {
        this.repo = repo;
        this.clock = clock;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public AuditEvent record(String entityType, String entityId, String action, String actor, String payload) {
        String prev = repo.findTopByOrderByIdDesc().map(AuditEvent::getHash).orElse(GENESIS);
        Instant now = Instant.now(clock);
        String hash = hash(prev, entityType, entityId, action, actor, payload, now);
        return repo.save(new AuditEvent(entityType, entityId, action, actor, payload, prev, hash, now));
    }

    @Transactional(readOnly = true)
    public Optional<Long> verifyChain() {
        String prev = GENESIS;
        for (AuditEvent e : repo.findAllByOrderByIdAsc()) {
            String expected = hash(prev, e.getEntityType(), e.getEntityId(), e.getAction(), e.getActor(), e.getPayload(), e.getCreatedAt());
            if (!e.getPrevHash().equals(prev) || !e.getHash().equals(expected)) {
                return Optional.of(e.getId()); // first broken link
            }
            prev = e.getHash();
        }
        return Optional.empty();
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
