package com.group14.dao.postgres;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.function.Supplier;

import com.group14.config.PostgresConnectionFactory;

public class JdbcConnectionManager {

    @FunctionalInterface
    public interface SqlWork<T> {
        T apply(Connection conn) throws SQLException;
    }

    private final PostgresConnectionFactory factory;
    private final ThreadLocal<Connection> active = new ThreadLocal<>();

    public JdbcConnectionManager(PostgresConnectionFactory factory) {
        this.factory = factory;
    }

    public <T> T execute(String operation, SqlWork<T> work) {
        Connection current = active.get();
        if (current != null) {
            try {
                return work.apply(current); // owned by the transaction; do not close
            } catch (SQLException e) {
                throw SqlExceptionTranslator.translate(operation, e);
            }
        }
        try (Connection conn = factory.getConnection()) {
            return work.apply(conn);
        } catch (SQLException e) {
            throw SqlExceptionTranslator.translate(operation, e);
        }

        
    }

    public <T> T inTransaction(Supplier<T> work) {
        if (active.get() != null) {
            return work.get(); // nested: the outermost call commits or rolls back
        }

        Connection conn = factory.getConnection();
        try {
            conn.setAutoCommit(false);
        } catch (SQLException e) {
            closeQuietly(conn);
            throw SqlExceptionTranslator.translate("starting transaction", e);
        }

        active.set(conn);
        try {
            T result = work.get();
            conn.commit();
            return result;
        } catch (SQLException e) { // from commit()
            rollbackQuietly(conn, e);
            throw SqlExceptionTranslator.translate("committing transaction", e);
        } catch (RuntimeException | Error e) {
            rollbackQuietly(conn, e);
            throw e;
        } finally {
            active.remove();
            closeQuietly(conn);
        }
    }
     public boolean isTransactionActive() {
        return active.get() != null;
    }

    /**
     * For operations that only make sense inside a transaction, such as
     * SELECT ... FOR UPDATE (the lock is released immediately under auto-commit).
     */
    public void requireTransaction(String operation) {
        if (active.get() == null) {
            throw new IllegalStateException(operation + " must run inside a TransactionRunner");
        }
    }

    private static void rollbackQuietly(Connection conn, Throwable original) {
        try {
            conn.rollback();
        } catch (SQLException rollbackFailure) {
            original.addSuppressed(rollbackFailure); // original error stays primary
        }
    }

    private static void closeQuietly(Connection conn) {
        try {
            conn.close();
        } catch (SQLException ignored) {
        }
    }

}
