package com.fintech.integrity.p05_idempotency;

import com.fintech.integrity.p01_support.KeyClaims;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManager;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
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
 * <p>Each reservation carries an owner token, which makes three failure modes safe:</p>
 * <ul>
 *   <li><b>Crash after reserve.</b> A reservation older than {@code fintech.idempotency.in-progress-timeout} is
 *       stale; the next attempt takes it over with a compare-and-set instead of getting 409 forever.</li>
 *   <li><b>Slow first attempt that was taken over.</b> Completion is a conditional update on (owner, IN_PROGRESS) in
 *       the business transaction; if it matches nothing, {@link IdempotencyExceptions.ReservationLostException}
 *       rolls the late effect back (fencing, as in module 11).</li>
 *   <li><b>In-doubt commit.</b> Release deletes only a row that is still IN_PROGRESS for this owner. If the commit
 *       actually landed, the row is COMPLETED, nothing is deleted, and a retry replays the stored response instead of
 *       repeating the effect.</li>
 * </ul>
 * <p>Fencing covers effects inside this database transaction only; external calls made by the operation need their
 * own idempotency key (derive it from this one). Completed keys should expire (24h is common) via a scheduled delete,
 * omitted here.</p>
 */
@Service
public class IdempotencyService {

    private final IdempotencyRecordRepository repo;
    private final EntityManager em;
    private final ObjectMapper json;
    private final Clock clock;
    private final TransactionTemplate newTx;
    private final TransactionTemplate joinTx;
    private final Duration inProgressTimeout;
    private final KeyClaims claims;

    public IdempotencyService(IdempotencyRecordRepository repo, EntityManager em, ObjectMapper json, Clock clock, PlatformTransactionManager txm,
                              KeyClaims claims,
                              @Value("${fintech.idempotency.in-progress-timeout:PT30S}") Duration inProgressTimeout) {
        this.claims = claims;
        this.repo = repo;
        this.em = em;
        this.json = json;
        this.clock = clock;
        this.inProgressTimeout = inProgressTimeout;
        this.newTx = new TransactionTemplate(txm);
        this.newTx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.joinTx = new TransactionTemplate(txm);
    }

    public <T> T execute(String key, Object request, Class<T> responseType, Supplier<T> operation) {
        String requestHash = hash(request);
        String owner = UUID.randomUUID().toString();
        IdempotencyRecord existing = reserve(key, requestHash, owner);
        if (existing != null) {
            if (!existing.getRequestHash().equals(requestHash)) throw new IdempotencyExceptions.PayloadMismatchException(key);
            if (existing.getStatus() == IdempotencyRecord.Status.COMPLETED) return read(existing.getResponseBody(), responseType);
            if (!takeOverIfStale(existing, owner)) throw new IdempotencyExceptions.InProgressException(key);
        }
        try {
            return joinTx.execute(status -> {
                T result = operation.get();
                int completed = em.createQuery("""
                                update IdempotencyRecord r set r.status = :completed, r.responseBody = :body
                                where r.key = :key and r.ownerToken = :owner and r.status = :inProgress""")
                        .setParameter("completed", IdempotencyRecord.Status.COMPLETED)
                        .setParameter("inProgress", IdempotencyRecord.Status.IN_PROGRESS)
                        .setParameter("body", write(result))
                        .setParameter("key", key)
                        .setParameter("owner", owner)
                        .executeUpdate();
                if (completed != 1) throw new IdempotencyExceptions.ReservationLostException(key); // fenced: roll the effect back
                return result;
            });
        } catch (RuntimeException e) {
            release(key, owner);
            throw e;
        }
    }

    /** Compare-and-set on (owner, IN_PROGRESS, reserved before the cut-off): exactly one stale-takeover wins. */
    private boolean takeOverIfStale(IdempotencyRecord existing, String newOwner) {
        Instant now = Instant.now(clock);
        if (!existing.getReservedAt().plus(inProgressTimeout).isBefore(now)) return false;
        Integer won = newTx.execute(s -> em.createQuery("""
                        update IdempotencyRecord r set r.ownerToken = :newOwner, r.reservedAt = :now
                        where r.key = :key and r.ownerToken = :oldOwner and r.status = :inProgress and r.reservedAt < :cutoff""")
                .setParameter("newOwner", newOwner)
                .setParameter("now", now)
                .setParameter("key", existing.getKey())
                .setParameter("oldOwner", existing.getOwnerToken())
                .setParameter("inProgress", IdempotencyRecord.Status.IN_PROGRESS)
                .setParameter("cutoff", now.minus(inProgressTimeout))
                .executeUpdate());
        return won != null && won == 1;
    }

    /** Release only what this attempt still owns and has not completed: safe even if the commit outcome is unknown. */
    private void release(String key, String owner) {
        newTx.executeWithoutResult(s -> em.createQuery(
                        "delete from IdempotencyRecord r where r.key = :key and r.ownerToken = :owner and r.status = :inProgress")
                .setParameter("key", key)
                .setParameter("owner", owner)
                .setParameter("inProgress", IdempotencyRecord.Status.IN_PROGRESS)
                .executeUpdate());
    }

    /**
     * @return null if we reserved the key, otherwise the pre-existing record.
     *
     * <p>A duplicate key is the expected outcome of every client retry, so it is a return value, not an exception:
     * {@code INSERT ... ON CONFLICT DO NOTHING} reports it as "0 rows inserted". A concurrent, still-uncommitted
     * reservation of the same key makes this insert wait for that transaction and then do nothing (PostgreSQL
     * semantics; see {@link KeyClaims} for the H2 fallback). No rollback, no ERROR log per retry.</p>
     *
     * <p>Historical pitfall kept for the interview: {@code repo.save()} on an entity with an <em>assigned</em> id calls
     * {@code merge}, which silently turns a second insert into an UPDATE; {@code persist} at least fails on flush.</p>
     */
    private IdempotencyRecord reserve(String key, String requestHash, String owner) {
        OffsetDateTime now = OffsetDateTime.ofInstant(Instant.now(clock), ZoneOffset.UTC);
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("idem_key", key);
        row.put("request_hash", requestHash);
        row.put("status", IdempotencyRecord.Status.IN_PROGRESS.name());
        row.put("created_at", now);
        row.put("owner_token", owner);
        row.put("reserved_at", now);
        Boolean reserved = newTx.execute(s -> claims.insertIfAbsent("idempotency_keys", "idem_key", row));
        if (Boolean.TRUE.equals(reserved)) return null;
        return newTx.execute(s -> repo.findById(key).orElseThrow());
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
