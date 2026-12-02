package com.group14.dao.postgres;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.sql.Connection;
import java.sql.SQLException;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import com.group14.config.PostgresConnectionFactory;
import com.group14.exception.DataAccessException;
import com.group14.exception.DuplicateRecordException;

@ExtendWith(MockitoExtension.class)
class JdbcConnectionManagerTest {

    @Mock PostgresConnectionFactory factory;
    @Mock Connection conn;

    private JdbcConnectionManager manager;

    @BeforeEach
    void setUp() {
        manager = new JdbcConnectionManager(factory);
    }

    @Test
    void executeOutsideTransactionOpensAndClosesConnection() throws SQLException {
        when(factory.getConnection()).thenReturn(conn);

        String result = manager.execute("op", c -> {
            assertSame(conn, c);
            return "ok";
        });

        assertEquals("ok", result);
        verify(conn).close();
    }

    @Test
    void executeTranslatesSqlException() throws SQLException {
        when(factory.getConnection()).thenReturn(conn);

        RuntimeException e = assertThrows(RuntimeException.class, () -> manager.execute("inserting user",
                c -> { throw new SQLException("dup", "23505"); }));

        assertInstanceOf(DuplicateRecordException.class, e);
        verify(conn).close();
    }

    @Test
    void inTransactionCommitsAndCloses() throws SQLException {
        when(factory.getConnection()).thenReturn(conn);

        String result = manager.inTransaction(() -> {
            assertTrue(manager.isTransactionActive());
            return "done";
        });

        assertEquals("done", result);
        assertFalse(manager.isTransactionActive());
        InOrder order = inOrder(conn);
        order.verify(conn).setAutoCommit(false);
        order.verify(conn).commit();
        order.verify(conn).close();
        verify(conn, never()).rollback();
    }

    @Test
    void inTransactionRollsBackOnRuntimeException() throws SQLException {
        when(factory.getConnection()).thenReturn(conn);
        IllegalStateException failure = new IllegalStateException("nope");

        IllegalStateException thrown = assertThrows(IllegalStateException.class,
                () -> manager.inTransaction(() -> { throw failure; }));

        assertSame(failure, thrown);
        verify(conn).rollback();
        verify(conn, never()).commit();
        verify(conn).close();
        assertFalse(manager.isTransactionActive());
    }

    @Test
    void rollbackFailureIsSuppressedNotThrown() throws SQLException {
        when(factory.getConnection()).thenReturn(conn);
        SQLException rollbackError = new SQLException("rollback failed");
        doThrow(rollbackError).when(conn).rollback();

        IllegalStateException thrown = assertThrows(IllegalStateException.class,
                () -> manager.inTransaction(() -> { throw new IllegalStateException("original"); }));

        assertEquals("original", thrown.getMessage());
        assertSame(rollbackError, thrown.getSuppressed()[0]);
    }

    @Test
    void commitFailureRollsBackAndTranslates() throws SQLException {
        when(factory.getConnection()).thenReturn(conn);
        doThrow(new SQLException("serialization", "40001")).when(conn).commit();

        DataAccessException e = assertThrows(DataAccessException.class, () -> manager.inTransaction(() -> 1));

        assertTrue(e.getMessage().contains("try again"));
        verify(conn).rollback();
        verify(conn).close();
    }

    @Test
    void executeInsideTransactionReusesConnectionWithoutClosing() throws SQLException {
        when(factory.getConnection()).thenReturn(conn);

        manager.inTransaction(() -> manager.execute("op", c -> {
            assertSame(conn, c);
            return null;
        }));

        verify(factory, times(1)).getConnection();
        verify(conn, times(1)).close(); // only by the transaction, not by execute
    }

    @Test
    void nestedTransactionsShareOuterTransaction() throws SQLException {
        when(factory.getConnection()).thenReturn(conn);

        manager.inTransaction(() -> manager.inTransaction(() -> "inner"));

        verify(factory, times(1)).getConnection();
        verify(conn, times(1)).commit();
    }

    @Test
    void requireTransactionThrowsOutsideTransaction() {
        assertThrows(IllegalStateException.class, () -> manager.requireTransaction("locking"));
    }

    @Test
    void requireTransactionPassesInsideTransaction() {
        when(factory.getConnection()).thenReturn(conn);
        manager.inTransaction(() -> {
            manager.requireTransaction("locking");
            return null;
        });
    }

    @Test
    void transactionRunnerDelegatesToManager() throws SQLException {
        when(factory.getConnection()).thenReturn(conn);
        JdbcTransactionRunner runner = new JdbcTransactionRunner(manager);

        assertEquals(5, runner.call(() -> 5));
        boolean[] ran = {false};
        runner.run(() -> ran[0] = true);

        assertTrue(ran[0]);
        verify(conn, times(2)).commit();
    }
}
