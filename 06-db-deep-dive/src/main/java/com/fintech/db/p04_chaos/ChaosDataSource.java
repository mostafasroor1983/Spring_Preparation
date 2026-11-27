package com.fintech.db.p04_chaos;

import org.springframework.jdbc.datasource.DelegatingDataSource;

import javax.sql.DataSource;
import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.SQLTransientConnectionException;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Failure injection at the JDBC boundary. Toggle from tests to prove that:
 * <ul>
 *   <li>connection acquisition failure -> clean CannotCreateTransactionException, nothing half-written</li>
 *   <li>commit failure -> the exception propagates and the transaction is not visible to others</li>
 * </ul>
 */
public class ChaosDataSource extends DelegatingDataSource {

    private final AtomicBoolean failOnGetConnection = new AtomicBoolean();
    private final AtomicBoolean failOnCommit = new AtomicBoolean();

    public ChaosDataSource(DataSource target) {
        super(target);
    }

    public void failOnGetConnection(boolean on) { failOnGetConnection.set(on); }
    public void failOnCommit(boolean on) { failOnCommit.set(on); }
    public void reset() { failOnGetConnection.set(false); failOnCommit.set(false); }

    @Override
    public Connection getConnection() throws SQLException {
        if (failOnGetConnection.get()) {
            throw new SQLTransientConnectionException("chaos: database unreachable");
        }
        Connection real = super.getConnection();
        if (!failOnCommit.get()) {
            return real;
        }
        return (Connection) Proxy.newProxyInstance(Connection.class.getClassLoader(), new Class<?>[]{Connection.class},
                (proxy, method, args) -> {
                    if ("commit".equals(method.getName()) && failOnCommit.get()) {
                        real.rollback();
                        throw new SQLException("chaos: connection lost during commit", "08006");
                    }
                    try {
                        return method.invoke(real, args);
                    } catch (java.lang.reflect.InvocationTargetException e) {
                        throw e.getCause();
                    }
                });
    }
}
