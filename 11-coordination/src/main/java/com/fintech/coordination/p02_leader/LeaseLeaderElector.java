package com.fintech.coordination.p02_leader;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.OptionalLong;

/**
 * Lease-based leader election on a relational DB (works anywhere you already have Postgres):
 * one row per election name; a candidate becomes leader by inserting the row or by taking over an expired lease.
 * The leader must heartbeat before {@code lease} elapses; the {@code fence} column increases on every takeover so
 * downstream systems can reject actions from a deposed leader (same idea as the lock fencing token).
 *
 * <p>Alternatives: ZooKeeper/etcd/Consul sessions, Kubernetes Lease objects (what Spring Cloud Kubernetes and
 * controller-runtime use).</p>
 */
public class LeaseLeaderElector {

    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;
    private final Clock clock;
    private final String name;
    private final String me;
    private final Duration lease;
    private volatile long fence = -1;

    public LeaseLeaderElector(JdbcTemplate jdbc, TransactionTemplate tx, Clock clock, String name, String me, Duration lease) {
        this.jdbc = jdbc; this.tx = tx; this.clock = clock; this.name = name; this.me = me; this.lease = lease;
    }

    /** Try to become (or stay) leader. @return the fence if leader. */
    public OptionalLong tryAcquireOrRenew() {
        Instant now = Instant.now(clock);
        Instant until = now.plus(lease);
        Long result = tx.execute(s -> {
            // Serialise candidates on the row (SELECT ... FOR UPDATE); insert if absent.
            var rows = jdbc.query("select holder, fence, expires_at from leader_lease where name = ? for update",
                    (rs, i) -> new Object[]{rs.getString(1), rs.getLong(2), rs.getTimestamp(3).toInstant()}, name);
            if (rows.isEmpty()) {
                jdbc.update("insert into leader_lease(name, holder, fence, expires_at) values (?,?,?,?)", name, me, 1L, until);
                return 1L;
            }
            String holder = (String) rows.get(0)[0];
            long currentFence = (Long) rows.get(0)[1];
            Instant expires = (Instant) rows.get(0)[2];
            if (holder.equals(me)) {                                  // heartbeat
                jdbc.update("update leader_lease set expires_at = ? where name = ?", until, name);
                return currentFence;
            }
            if (expires.isBefore(now)) {                              // takeover of an expired lease
                jdbc.update("update leader_lease set holder = ?, fence = ?, expires_at = ? where name = ?", me, currentFence + 1, until, name);
                return currentFence + 1;
            }
            return null;
        });
        fence = result == null ? -1 : result;
        return result == null ? OptionalLong.empty() : OptionalLong.of(result);
    }

    public boolean isLeader() { return fence > 0; }
    public long fence() { return fence; }

    /**
     * Expire the lease instead of deleting the row: deleting would reset the fence to 1 for the next leader, and a
     * deposed leader still holding fence 2 would then out-rank it. Fencing tokens must never go backwards.
     */
    public void resign() {
        tx.executeWithoutResult(s -> jdbc.update("update leader_lease set expires_at = ? where name = ? and holder = ?",
                Instant.EPOCH, name, me));
        fence = -1;
    }
}
