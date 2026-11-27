package com.fintech.scaling.p06_cqrs;

import com.fintech.scaling.p05_eventsourcing.WalletRepository;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.Optional;

/** Two read paths: fast/eventually-consistent (projection) and slow/strongly-consistent (replay the stream). */
@Service
public class WalletQueryService {

    private final WalletBalanceProjection projection;
    private final WalletRepository wallets;

    public WalletQueryService(WalletBalanceProjection projection, WalletRepository wallets) {
        this.projection = projection;
        this.wallets = wallets;
    }

    public Optional<BigDecimal> eventuallyConsistentBalance(String id) {
        return Optional.ofNullable(projection.get(id)).map(WalletBalanceProjection.View::balance);
    }

    public BigDecimal stronglyConsistentBalance(String id) {
        return wallets.load(id).balance();
    }
}
