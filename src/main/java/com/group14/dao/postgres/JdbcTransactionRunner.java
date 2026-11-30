package com.group14.dao.postgres;

import java.util.function.Supplier;

import com.group14.dao.banking.TransactionRunner;

// JDBC implementation of TransactionRunner; delegates to the connection manager.
public class JdbcTransactionRunner implements TransactionRunner {
    private final JdbcConnectionManager connections;

    public JdbcTransactionRunner(JdbcConnectionManager connections) {
        this.connections = connections;
    }

    @Override
    public <T> T call(Supplier<T> work) {
        return connections.inTransaction(work);
    }

    @Override
    public void run(Runnable work) {
        connections.inTransaction(() -> {
            work.run();
            return null;
        });
    }
}