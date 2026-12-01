package com.group14.dao.postgres;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import com.group14.dao.banking.TransactionDao;
import com.group14.dao.banking.TransactionFilter;
import com.group14.exception.DataAccessException;
import com.group14.model.Transaction;
import com.group14.model.enums.TransactionType;

public class JdbcTransactionDao implements TransactionDao{
    private static final String COLUMNS = "transaction_id, account_id, transaction_type, quantity, "
                    + "related_account_id, initiated_by_employee_id, created_at";

    private static final String INSERT =
            "INSERT INTO transactions "
                    + "(account_id, transaction_type, quantity, related_account_id, initiated_by_employee_id) "
                    + "VALUES (?, ?, ?, ?, ?) RETURNING " + COLUMNS;

    private static final String SELECT_BY_ID =
            "SELECT " + COLUMNS + " FROM transactions WHERE transaction_id = ?";

    private final JdbcQueryHelper db;

    public JdbcTransactionDao(JdbcConnectionManager connections) {
        this.db = new JdbcQueryHelper(connections);
    }

    @Override
    public Transaction insert(Transaction t) {
        if (t.getTransactionId() != null) {
            throw new IllegalArgumentException("Transaction already has id, cannot be overwritten");
        }
        return db.insertReturning("inserting transaction", INSERT, ps -> {
            ps.setLong(1, t.getAccountId());
            ps.setString(2, t.getType().name());
            ps.setBigDecimal(3, t.getQuantity());
            setNullableLong(ps, 4, t.getRelatedAccountId());
            setNullableLong(ps, 5, t.getInitiatedByEmployeeId());
        }, JdbcTransactionDao::mapRow); // returns the DB-assigned ID and created_at
    }

    @Override
    public Optional<Transaction> findById(Long transactionId) {
        return db.queryOne("finding transaction", SELECT_BY_ID,
        ps ->  ps.setLong(1, transactionId), JdbcTransactionDao::mapRow);
    }

    @Override
    public List<Transaction> find(TransactionFilter filter) {
        List<String> conditions = new ArrayList<>();
        List<Object> params = new ArrayList<>();

        filter.getAccountId().ifPresent(id -> {
            conditions.add("(account_id = ? OR related_account_id = ?)");
            params.add(id);
            params.add(id);
        });

        filter.getUserId().ifPresent(id -> {
            conditions.add("(account_id IN (SELECT account_id FROM user_accounts_join WHERE user_id = ?) "
                    + "OR related_account_id IN (SELECT account_id FROM user_accounts_join WHERE user_id = ?))");
            params.add(id);
            params.add(id);
        });
        // The other account must also be involved. ANDed with the scope above, this finds
        // transactions between the scope and that account.
        filter.getCounterpartyAccountId().ifPresent(id -> {
            conditions.add("(account_id = ? OR related_account_id = ?)");
            params.add(id);
            params.add(id);
        });

        if (!filter.getTypes().isEmpty()) {
            conditions.add("transaction_type IN (" + placeholders(filter.getTypes().size()) + ")");
            for (TransactionType type : filter.getTypes()) {
                params.add(type.name());
            }
        }

        filter.getFrom().ifPresent(v -> { conditions.add("created_at >= ?"); params.add(v); });
        filter.getTo().ifPresent(v -> { conditions.add("created_at < ?"); params.add(v); });
        filter.getMinAmount().ifPresent(v -> { conditions.add("quantity >= ?"); params.add(v); });
        filter.getMaxAmount().ifPresent(v -> { conditions.add("quantity <= ?"); params.add(v); });
        filter.getInitiatedByEmployeeId().ifPresent(v -> {
            conditions.add("initiated_by_employee_id = ?");
            params.add(v);
        });
        filter.getEmployeeInitiated().ifPresent(flag -> conditions.add(
                flag ? "initiated_by_employee_id IS NOT NULL" : "initiated_by_employee_id IS NULL"));

        StringBuilder sql = new StringBuilder("SELECT " + COLUMNS + " FROM transactions");
        if (!conditions.isEmpty()) {
            sql.append(" WHERE ").append(String.join(" AND ", conditions));
        }

        // created_at is the transaction start time, so ties are possible. break by by ID.
        sql.append(filter.isNewestFirst()
                ? " ORDER BY created_at DESC, transaction_id DESC"
                : " ORDER BY created_at ASC, transaction_id ASC");
        sql.append(" LIMIT ? OFFSET ?");
        params.add(filter.getLimit());
        params.add(filter.getOffset());

        return db.query("finding transactions", sql.toString(), ps -> {
            int i = 1;
            for (Object p : params) {
                ps.setObject(i++, p);
            }
        }, JdbcTransactionDao::mapRow);
    }

    //HELPERS

    /** Returns a number of placeholders for variable sized SQL query arguments */
    private static String placeholders(int count) {
        return String.join(", ", java.util.Collections.nCopies(count, "?"));
    }

    private static void setNullableLong(PreparedStatement ps, int index, Optional<Long> value)
            throws SQLException {
        if (value.isPresent()) {
            ps.setLong(index, value.get());
        } else {
            ps.setNull(index, Types.BIGINT);
        }
    }

    /** Maps the current row (columns in COLUMNS order) to a Transaction. */
    private static Transaction mapRow(ResultSet rs) throws SQLException {
        long id = rs.getLong("transaction_id");
        try {
            return new Transaction(
                    id,
                    rs.getLong("account_id"),
                    TransactionType.valueOf(rs.getString("transaction_type")),
                    rs.getBigDecimal("quantity"),
                    rs.getObject("related_account_id", Long.class),          // null if SQL NULL
                    rs.getObject("initiated_by_employee_id", Long.class),    // null if SQL NULL
                    rs.getObject("created_at", OffsetDateTime.class));
        } catch (IllegalArgumentException e) {
            throw new DataAccessException(
                    "Transaction " + id + " has an unrecognized transaction_type value", e);
        }
    }
}
