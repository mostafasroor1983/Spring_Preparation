package com.fintech.coordination.p01_lock;

import java.time.Duration;
import java.util.OptionalLong;

/**
 * A distributed lock that hands out a <b>fencing token</b>: a number that strictly increases with each successful
 * acquisition. Protected resources must reject operations carrying a token lower than the highest they have seen.
 * Without this, a client that was paused (GC, network partition) past the lock TTL can wake up believing it still
 * holds the lock and corrupt data (Kleppmann's critique of Redlock).
 */
public interface LockStore {
    /** @return the fencing token if acquired, empty if someone else holds the lock. */
    OptionalLong tryAcquire(String key, String owner, Duration ttl);

    /** Extend the TTL if (and only if) we still own the lock. */
    boolean renew(String key, String owner, Duration ttl);

    /** Release only if we still own it (never delete someone else's lock). */
    boolean release(String key, String owner);
}
