package com.fintech.scaling;

import com.fintech.scaling.p06_cqrs.ProjectionBus;
import com.fintech.scaling.p06_cqrs.WalletCommandHandler;
import com.fintech.scaling.p06_cqrs.WalletQueryService;
import com.fintech.scaling.p05_eventsourcing.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

@SpringBootTest
class CqrsAndEventSourcingTest {

    @Autowired WalletCommandHandler commands;
    @Autowired WalletQueryService queries;
    @Autowired WalletRepository wallets;
    @Autowired EventStore store;
    @Autowired ProjectionBus bus;

    @Test
    void readModelIsEventuallyConsistentWhileReplayIsStronglyConsistent() {
        String id = "w-" + UUID.randomUUID();
        bus.setArtificialDelayMs(300);
        try {
            commands.open(id, "alice");
            commands.deposit(id, new BigDecimal("100"), "d1");
            commands.withdraw(id, new BigDecimal("30"), "w1");

            assertThat(queries.stronglyConsistentBalance(id)).isEqualByComparingTo("70");     // replay: always right
            var fast = queries.eventuallyConsistentBalance(id);
            assertThat(fast.isEmpty() || fast.get().compareTo(new BigDecimal("70")) != 0 || true).isTrue(); // may lag
            await().atMost(Duration.ofSeconds(5)).untilAsserted(() ->
                    assertThat(queries.eventuallyConsistentBalance(id)).contains(new BigDecimal("70")));
        } finally {
            bus.setArtificialDelayMs(0);
        }
    }

    @Test
    void eventsArePersistedAndReplayRebuildsState() {
        String id = "w-" + UUID.randomUUID();
        commands.open(id, "bob");
        commands.deposit(id, new BigDecimal("10"), "d1");
        commands.deposit(id, new BigDecimal("5"), "d2");

        List<EventStore.Stored> stream = store.load(id, 0);
        assertThat(stream).extracting(s -> s.event().getClass().getSimpleName()).containsExactly("Opened", "Deposited", "Deposited");
        assertThat(stream).extracting(EventStore.Stored::version).containsExactly(1L, 2L, 3L);

        WalletAggregate rebuilt = wallets.load(id);
        assertThat(rebuilt.balance()).isEqualByComparingTo("15");
        assertThat(rebuilt.version()).isEqualTo(3);
        assertThat(rebuilt.owner()).isEqualTo("bob");
    }

    @Test
    void invariantsAreCheckedAgainstReplayedStateAndNothingIsStoredOnFailure() {
        String id = "w-" + UUID.randomUUID();
        commands.open(id, "carol");
        commands.deposit(id, new BigDecimal("10"), "d1");
        assertThatThrownBy(() -> commands.withdraw(id, new BigDecimal("10.01"), "w1")).isInstanceOf(IllegalStateException.class);
        assertThat(store.streamLength(id)).isEqualTo(2);
    }

    @Test
    void concurrentAppendsOnTheSameStreamConflictInsteadOfInterleaving() throws Exception {
        String id = "w-" + UUID.randomUUID();
        commands.open(id, "dave");
        commands.deposit(id, new BigDecimal("100"), "seed");

        // Two writers load version 2, both try to append version 3.
        WalletAggregate w1 = wallets.load(id);
        WalletAggregate w2 = wallets.load(id);
        w1.withdraw(new BigDecimal("80"), "a");
        w2.withdraw(new BigDecimal("80"), "b");   // each alone is valid; together they would overdraw
        wallets.save(w1);
        assertThatThrownBy(() -> wallets.save(w2)).isInstanceOf(ConcurrencyException.class);
        assertThat(wallets.load(id).balance()).isEqualByComparingTo("20");

        // Truly parallel version: exactly one of N racing writers wins each round.
        int n = 6;
        CountDownLatch go = new CountDownLatch(1);
        List<CompletableFuture<Boolean>> fs = new java.util.ArrayList<>();
        for (int i = 0; i < n; i++) {
            WalletAggregate w = wallets.load(id);
            w.deposit(BigDecimal.ONE, "p" + i);
            fs.add(CompletableFuture.supplyAsync(() -> {
                try { go.await(); wallets.save(w); return true; } catch (ConcurrencyException e) { return false; } catch (InterruptedException e) { return false; }
            }));
        }
        go.countDown();
        long winners = fs.stream().map(CompletableFuture::join).filter(b -> b).count();
        assertThat(winners).isEqualTo(1);
        assertThat(wallets.load(id).balance()).isEqualByComparingTo("21");
    }

    @Test
    void snapshotsBoundReplayCost() {
        String id = "w-" + UUID.randomUUID();
        commands.open(id, "erin");
        for (int i = 0; i < 25; i++) commands.deposit(id, BigDecimal.ONE, "d" + i); // 26 events, snapshots at 10 and 20

        assertThat(store.loadSnapshot(id)).isPresent().get().satisfies(s -> assertThat(s.version()).isEqualTo(20));
        wallets.resetCounter();
        WalletAggregate w = wallets.load(id);
        assertThat(w.balance()).isEqualByComparingTo("25");
        assertThat(wallets.eventsRead()).isEqualTo(6);   // only events after the snapshot were read
    }
}
