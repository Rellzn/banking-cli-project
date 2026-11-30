package com.group14.dao.postgres;

import java.sql.SQLException;

import org.postgresql.util.PSQLException;

import com.group14.exception.AccountStatusException;
import com.group14.exception.BankingException;
import com.group14.exception.DataAccessException;
import com.group14.exception.DuplicateRecordException;
import com.group14.exception.InsufficientFundsException;
import com.group14.exception.ValidationException;


//translates and wraps PSQL errors into friendlier application errors

public final class SqlExceptionTranslator {
    private SqlExceptionTranslator() {}

    /** @param operation short phrase for messages, e.g. "inserting user" */
    public static BankingException translate(String operation, SQLException e) {
        String state = e.getSQLState();
        if (state == null) {
            return generic(operation, e);
        }
        switch (state) {
            case "23505" -> {
                // unique_violation
                return uniqueViolation(e);
            }
            case "23514" -> {
                // check_violation
                return checkViolation(operation, e);
            }
            case "23503" -> {
                // foreign_key_violation
                return new DataAccessException("Database error while " + operation
                        + ": a referenced record does not exist or is still in use", e);
            }
            case "40001", "40P01" -> // serialization_failure
            {
                // deadlock_detected
                return new DataAccessException(
                        "The operation conflicted with another one; please try again", e);
            }
            default -> {
                if (state.startsWith("08")) { // connection exception class
                    return new DataAccessException("The database is unavailable", e);
                }
                return generic(operation, e);
            }
        }
        // serialization_failure
            }

    private static BankingException generic(String operation, SQLException e) {
        return new DataAccessException("Database error while " + operation, e);
    }

    private static BankingException uniqueViolation(SQLException e) {
        String c = constraint(e);
        if (c.contains("user_name")) {
            return new DuplicateRecordException("That username is already taken", e);
        }
        if (c.equals("user_accounts_join_pkey")) {
            return new DuplicateRecordException("That user is already linked to this account", e);
        }
        return new DuplicateRecordException("A record with the same unique value already exists", e);
    }

    private static BankingException checkViolation(String operation, SQLException e) {
        return switch (constraint(e)) {
            case "accounts_balance_check" -> new InsufficientFundsException(
                                    "Insufficient funds: the balance cannot go below zero", e);
            case "closed_requires_zero_balance" -> new AccountStatusException(
                                    "An account can only be closed when its balance is zero", e);
            case "transactions_quantity_check" -> new ValidationException("Amount must be greater than zero", e);
            case "transfer_has_destination" -> new ValidationException(
                                    "A transfer needs a destination account, and other transaction types must not have one", e);
            case "transfer_to_other_account" -> new ValidationException("Cannot transfer to the same account", e);
            default -> generic(operation, e);
        };
    }

    /** Violated constraint's name, or "" if the driver didn't report one. */
    private static String constraint(SQLException e) {
        if (e instanceof PSQLException p && p.getServerErrorMessage() != null) {
            String name = p.getServerErrorMessage().getConstraint();
            if (name != null) {
                return name;
            }
        }
        return "";
    }
}