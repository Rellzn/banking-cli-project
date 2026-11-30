package com.group14.dao.postgres;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

import com.group14.dao.banking.AccountDao;
import com.group14.exception.DataAccessException;
import com.group14.model.Account;
import com.group14.model.enums.AccountStatus;
import com.group14.model.enums.AccountType;

public class JdbcAccountDao implements AccountDao {

    private static final String COLUMNS = "account_id, balance, account_type, status, created_at, updated_at";

    private static final String INSERT =
            "INSERT INTO accounts (balance, account_type, status) VALUES (?, ?, ?) "
                    + "RETURNING " + COLUMNS;

    private static final String SELECT_BY_ID =
            "SELECT " + COLUMNS + " FROM accounts WHERE account_id = ?";

    private static final String SELECT_BY_ID_FOR_UPDATE = SELECT_BY_ID + " FOR UPDATE";

    private static final String SELECT_BY_USER =
            "SELECT a.account_id, a.balance, a.account_type, a.status, a.created_at, a.updated_at "
                    + "FROM accounts a JOIN user_accounts_join j ON j.account_id = a.account_id "
                    + "WHERE j.user_id = ? ORDER BY a.account_id";

    private static final String UPDATE =
            "UPDATE accounts SET balance = ?, status = ?, updated_at = now() WHERE account_id = ?";

    private static final String LINK =
            "INSERT INTO user_accounts_join (user_id, account_id) VALUES (?, ?)";

    private static final String UNLINK =
            "DELETE FROM user_accounts_join WHERE user_id = ? AND account_id = ?";

    private static final String IS_OWNER =
            "SELECT 1 FROM user_accounts_join WHERE user_id = ? AND account_id = ?";

    private final JdbcConnectionManager connections;
    private final JdbcQueryHelper db;

    public JdbcAccountDao(JdbcConnectionManager connections) {
        this.connections = connections;
        this.db = new JdbcQueryHelper(connections);
    }

    @Override
    public Account insert(Account newAccount) {
        return db.insertReturning("inserting account", INSERT, ps -> {
            ps.setBigDecimal(1, newAccount.getBalance());
            ps.setString(2, newAccount.getAccountType().name());
            ps.setString(3, newAccount.getStatus().name());
        }, JdbcAccountDao::mapRow);
    }

    @Override
    public Optional<Account> findById(Long accountId) {
        return db.queryOne("finding account", SELECT_BY_ID,
            ps -> ps.setLong(1, accountId), JdbcAccountDao::mapRow);
    }

    @Override
    public Optional<Account> findByIdForUpdate(Long accountId) {
        connections.requireTransaction("Locking an account");
        return db.queryOne("locking account", SELECT_BY_ID_FOR_UPDATE,
            ps -> ps.setLong(1, accountId), JdbcAccountDao::mapRow);
    }

    @Override
    public boolean update(Account account) {
        if (account.getAccountId() == null) {
            throw new IllegalArgumentException("Cannot update an account that has not been saved");
        }
        connections.requireTransaction("Updating an account");
        return db.update("updating account", UPDATE, ps -> {
            ps.setBigDecimal(1, account.getBalance());
            ps.setString(2, account.getStatus().name());
            ps.setLong(3, account.getAccountId());
        });
    }

    @Override
    public List<Account> findByUserId(Long userId) {
         return db.query("finding accounts for user", SELECT_BY_USER,
            ps -> ps.setLong(1, userId), JdbcAccountDao::mapRow);
    }

    @Override
    public void linkUserToAccount(Long userId, Long accountId) {
        db.update("linking user to account", LINK, ps -> {
            ps.setLong(1, userId);
            ps.setLong(2, accountId);
        });
    }

    @Override
    public boolean unlinkUserFromAccount(Long userId, Long accountId) {
        return db.update("unlinking user from account", UNLINK, ps -> {
            ps.setLong(1, userId);
            ps.setLong(2, accountId);
        });
    }

    @Override
    public boolean isOwner(Long userId, Long accountId) {
        return db.exists("checking account ownership", IS_OWNER, ps -> {
            ps.setLong(1, userId);
            ps.setLong(2, accountId);
        });
    }



     /** Maps the current row (columns in COLUMNS order) to an Account. */
    private static Account mapRow(ResultSet rs) throws SQLException {
        long id = rs.getLong("account_id");
        try {
            return new Account(
                    id,
                    rs.getBigDecimal("balance"),
                    AccountType.valueOf(rs.getString("account_type")),
                    AccountStatus.valueOf(rs.getString("status")),
                    rs.getObject("created_at", OffsetDateTime.class),
                    rs.getObject("updated_at", OffsetDateTime.class));
        } catch (IllegalArgumentException e) {
            throw new DataAccessException(
                    "Account " + id + " has an unrecognized account_type or status value", e);
        }
    }

 

    
}
