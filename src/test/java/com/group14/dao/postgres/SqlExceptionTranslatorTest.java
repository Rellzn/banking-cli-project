package com.group14.dao.postgres;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.sql.SQLException;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.postgresql.util.PSQLException;
import org.postgresql.util.ServerErrorMessage;

import com.group14.exception.AccountStatusException;
import com.group14.exception.BankingException;
import com.group14.exception.DataAccessException;
import com.group14.exception.DuplicateRecordException;
import com.group14.exception.InsufficientFundsException;
import com.group14.exception.ValidationException;

class SqlExceptionTranslatorTest {

    /** A PSQLException carrying a SQLSTATE and constraint name, as the server would send it. */
    private static PSQLException psql(String sqlState, String constraint) {
        String raw = "SERROR\0C" + sqlState + "\0Mconstraint violated\0n" + constraint + "\0";
        return new PSQLException(new ServerErrorMessage(raw));
    }

    private static BankingException translate(SQLException e) {
        return SqlExceptionTranslator.translate("testing", e);
    }

    @Test
    void nullStateIsGenericDataAccessError() {
        SQLException cause = new SQLException("boom");
        BankingException result = translate(cause);
        assertEquals(DataAccessException.class, result.getClass());
        assertEquals("Database error while testing", result.getMessage());
        assertSame(cause, result.getCause());
    }

    @Test
    void uniqueViolationOnUserName() {
        BankingException result = translate(psql("23505", "users_user_name_key"));
        assertInstanceOf(DuplicateRecordException.class, result);
        assertEquals("That username is already taken", result.getMessage());
    }

    @Test
    void uniqueViolationOnAccountLink() {
        BankingException result = translate(psql("23505", "user_accounts_join_pkey"));
        assertInstanceOf(DuplicateRecordException.class, result);
        assertTrue(result.getMessage().contains("already linked"));
    }

    @Test
    void uniqueViolationWithoutConstraintName() {
        BankingException result = translate(new SQLException("dup", "23505"));
        assertInstanceOf(DuplicateRecordException.class, result);
    }

    @Test
    void balanceCheckBecomesInsufficientFunds() {
        assertInstanceOf(InsufficientFundsException.class, translate(psql("23514", "accounts_balance_check")));
    }

    @Test
    void closedRequiresZeroBalanceBecomesAccountStatus() {
        assertInstanceOf(AccountStatusException.class, translate(psql("23514", "closed_requires_zero_balance")));
    }

    @ParameterizedTest
    @ValueSource(strings = {"transactions_quantity_check", "transfer_has_destination", "transfer_to_other_account"})
    void transactionChecksBecomeValidation(String constraint) {
        assertInstanceOf(ValidationException.class, translate(psql("23514", constraint)));
    }

    @Test
    void unknownCheckIsGeneric() {
        assertEquals(DataAccessException.class, translate(psql("23514", "something_else")).getClass());
    }

    @Test
    void foreignKeyViolation() {
        BankingException result = translate(new SQLException("fk", "23503"));
        assertEquals(DataAccessException.class, result.getClass());
        assertTrue(result.getMessage().contains("referenced record"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"40001", "40P01"})
    void concurrencyFailuresAskToRetry(String state) {
        BankingException result = translate(new SQLException("conflict", state));
        assertEquals(DataAccessException.class, result.getClass());
        assertTrue(result.getMessage().contains("try again"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"08000", "08001", "08006"})
    void connectionErrorsReportUnavailable(String state) {
        assertEquals("The database is unavailable", translate(new SQLException("down", state)).getMessage());
    }

    @Test
    void otherStatesAreGeneric() {
        assertEquals("Database error while testing", translate(new SQLException("x", "42601")).getMessage());
    }
}
