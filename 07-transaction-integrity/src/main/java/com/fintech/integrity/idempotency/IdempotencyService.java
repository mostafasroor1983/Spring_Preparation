package com.fintech.integrity.idempotency;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManager;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Instant;
import java.util.HexFormat;
import java.util.function.Supplier;

/**
 * Idempotency-key protocol (Stripe style):
 * <ol>
 *   <li><b>Reserve</b> the key in its own short transaction (INSERT, status IN_PROGRESS). A unique violation means
 *       someone got there first: return the stored response if COMPLETED (after checking the request hash), or
 *       409 if still IN_PROGRESS.</li>
 *   <li><b>Execute</b> the business operation and <b>complete</b> the key in the <em>same</em> transaction, so the
 *       side effect and "I have done this" are atomic.</li>
 *   <li>If the operation throws, <b>release</b> the key (separate transaction) so the client can retry.</li>
 * </ol>
 * Keys should expire (24h is common); expiry is a scheduled delete, omitted here.
 */
@Service
public class IdempotencyService {

    private final IdempotencyRecordRepository repo;
    private final EntityManager em;
    private final ObjectMapper json;
    private final Clock clock;
    private final TransactionTemplate newTx;
    private final TransactionTemplate joinTx;

    public IdempotencyService(IdempotencyRecordRepository repo, EntityManager em, ObjectMapper json, Clock clock, PlatformTransactionManager txm) {
        this.repo = repo;
        this.em = em;
        this.json = json;
        this.clock = clock;
        this.newTx = new TransactionTemplate(txm);
        this.newTx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.joinTx = new TransactionTemplate(txm);
    }

    public <T> T execute(String key, Object request, Class<T> responseType, Supplier<T> operation) {
        String requestHash = hash(request);
        IdempotencyRecord existing = reserve(key, requestHash);
        if (existing != null) {
            if (!existing.getRequestHash().equals(requestHash)) throw new IdempotencyExceptions.PayloadMismatchException(key);
            if (existing.getStatus() != IdempotencyRecord.Status.COMPLETED) throw new IdempotencyExceptions.InProgressException(key);
            return read(existing.getResponseBody(), responseType);
        }
        try {
            return joinTx.execute(status -> {
                T result = operation.get();
                IdempotencyRecord rec = repo.findById(key).orElseThrow();
                rec.complete(write(result));
                return result;
            });
        } catch (RuntimeException e) {
            newTx.executeWithoutResult(s -> repo.deleteById(key)); // release so a retry can succeed
            throw e;
        }
    }

    /**
     * @return null if we reserved the key, otherwise the pre-existing record.
     * <p>Pitfall: {@code repo.save()} on an entity with an <em>assigned</em> id calls {@code merge}, which silently
     * turns the second insert into an UPDATE (no unique violation, no protection). Use {@code persist} (or implement
     * {@code Persistable}) so a duplicate key fails at flush time.</p>
     */
    private IdempotencyRecord reserve(String key, String requestHash) {
        try {
            newTx.executeWithoutResult(s -> {
                em.persist(new IdempotencyRecord(key, requestHash, Instant.now(clock)));
                em.flush();
            });
            return null;
        } catch (RuntimeException e) {
            if (!com.fintech.integrity.DuplicateKeys.isDuplicateKey(e)) throw e;
            return newTx.execute(s -> repo.findById(key).orElseThrow());
        }
    }

    private String write(Object o) {
        try { return json.writeValueAsString(o); } catch (JsonProcessingException e) { throw new IllegalStateException(e); }
    }

    private <T> T read(String body, Class<T> type) {
        try { return json.readValue(body, type); } catch (JsonProcessingException e) { throw new IllegalStateException(e); }
    }

    private String hash(Object request) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(write(request).getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
