package com.fintech.scaling.p02_replica;

import org.springframework.jdbc.datasource.lookup.AbstractRoutingDataSource;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.function.BooleanSupplier;

/**
 * Routes read-only transactions to the replica, everything else to the primary. Two guards:
 * <ul>
 *   <li>{@code forcePrimary} (read-your-writes): a user who just wrote must read from the primary for a while</li>
 *   <li>{@code replicaHealthy}: when the replica is down, degrade to the primary instead of failing reads</li>
 * </ul>
 * GOTCHA: {@code DataSourceTransactionManager.doBegin} fetches the connection BEFORE
 * {@code prepareSynchronization} sets the read-only flag, so a plain routing datasource always sees
 * {@code readOnly=false} and routes to the primary. Wrap it in {@link org.springframework.jdbc.datasource.LazyConnectionDataSourceProxy}
 * so the physical connection (and therefore this lookup) is deferred until the first statement.
 */
public class ReplicaRoutingDataSource extends AbstractRoutingDataSource {

    public enum Target { PRIMARY, REPLICA }

    private final BooleanSupplier forcePrimary;
    private final BooleanSupplier replicaHealthy;
    private final ThreadLocal<Target> lastTarget = new ThreadLocal<>();

    public ReplicaRoutingDataSource(BooleanSupplier forcePrimary, BooleanSupplier replicaHealthy) {
        this.forcePrimary = forcePrimary;
        this.replicaHealthy = replicaHealthy;
    }

    @Override
    protected Object determineCurrentLookupKey() {
        boolean readOnly = TransactionSynchronizationManager.isCurrentTransactionReadOnly();
        Target t = (readOnly && replicaHealthy.getAsBoolean() && !forcePrimary.getAsBoolean()) ? Target.REPLICA : Target.PRIMARY;
        lastTarget.set(t);
        return t;
    }

    /** Where the current thread's most recent connection lookup went (for tests and debugging). */
    public Target lastTarget() { return lastTarget.get(); }
}
