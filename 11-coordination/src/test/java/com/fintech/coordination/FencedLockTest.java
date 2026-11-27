package com.fintech.coordination;

import com.fintech.coordination.p01_lock.FencedStorage;
import com.fintech.coordination.p01_lock.InMemoryLockStore;
import com.fintech.coordination.p01_lock.LockStore;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.OptionalLong;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class FencedLockTest {

    /** A clock the test can move forward: no sleeping, no flakiness. */
    static class MutableClock extends Clock {
        private final AtomicReference<Instant> now = new AtomicReference<>(Instant.parse("2025-01-01T00:00:00Z"));
        @Override public ZoneOffset getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(java.time.ZoneId zone) { return this; }
        @Override public Instant instant() { return now.get(); }
        void advance(Duration d) { now.updateAndGet(i -> i.plus(d)); }
    }

    final MutableClock clock = new MutableClock();
    final LockStore locks = new InMemoryLockStore(clock);
    final FencedStorage storage = new FencedStorage();

    @Test
    void mutualExclusionAndOwnerOnlyRelease() {
        assertThat(locks.tryAcquire("settlement", "A", Duration.ofSeconds(10))).isPresent();
        assertThat(locks.tryAcquire("settlement", "B", Duration.ofSeconds(10))).isEmpty();
        assertThat(locks.release("settlement", "B")).isFalse();      // B cannot delete A's lock
        assertThat(locks.release("settlement", "A")).isTrue();
        assertThat(locks.tryAcquire("settlement", "B", Duration.ofSeconds(10))).isPresent();
    }

    @Test
    void renewExtendsOnlyWhileHeld() {
        locks.tryAcquire("k", "A", Duration.ofSeconds(5));
        clock.advance(Duration.ofSeconds(4));
        assertThat(locks.renew("k", "A", Duration.ofSeconds(5))).isTrue();
        clock.advance(Duration.ofSeconds(4));
        assertThat(locks.tryAcquire("k", "B", Duration.ofSeconds(5))).isEmpty(); // still A's thanks to the renew
        clock.advance(Duration.ofSeconds(2));
        assertThat(locks.renew("k", "A", Duration.ofSeconds(5))).isFalse();      // expired: renew refused
    }

    @Test
    void failureInjection_pausedClientWithExpiredLockIsFencedOut() {
        // A acquires (token 1) and then stalls (GC pause / network partition) longer than the TTL.
        long tokenA = locks.tryAcquire("ledger-close", "A", Duration.ofSeconds(5)).orElseThrow();
        clock.advance(Duration.ofSeconds(6));

        // B legitimately acquires (token 2) and writes.
        long tokenB = locks.tryAcquire("ledger-close", "B", Duration.ofSeconds(5)).orElseThrow();
        assertThat(tokenB).isGreaterThan(tokenA);
        storage.write("ledger-close", tokenB, "B-closed-day");

        // A wakes up, still believes it is the owner, tries to write with its stale token: REJECTED.
        assertThatThrownBy(() -> storage.write("ledger-close", tokenA, "A-closed-day")).isInstanceOf(FencedStorage.StaleTokenException.class);
        assertThat(storage.writes()).containsExactly("ledger-close=B-closed-day@" + tokenB);
        // Without fencing, A's write would have silently overwritten B's: the lock alone cannot prevent this.
    }

    @Test
    void tokensAreMonotonicAcrossAcquisitions() {
        OptionalLong t1 = locks.tryAcquire("x", "A", Duration.ofSeconds(1));
        locks.release("x", "A");
        OptionalLong t2 = locks.tryAcquire("x", "A", Duration.ofSeconds(1));
        assertThat(t2.getAsLong()).isGreaterThan(t1.getAsLong());
    }
}
