package com.group14.dao.postgres;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import com.group14.dao.banking.UserDao;
import com.group14.model.User;

public class JdbcUserDao implements UserDao {

    //prepared statements

    private static final String COLUMNS = "user_id, first_name, last_name, user_name, password";

    private static final String INSERT =
            "INSERT INTO users (first_name, last_name, user_name, password) "
                    + "VALUES (?, ?, ?, ?) RETURNING " + COLUMNS;

    private static final String SELECT_BY_USER_NAME =
            "SELECT " + COLUMNS + " FROM users WHERE user_name = ?";

    private static final String SELECT_BY_ID =
            "SELECT " + COLUMNS + " FROM users WHERE user_id = ?";

    private static final String UPDATE_PROFILE =
            "UPDATE users SET first_name = ?, last_name = ?, user_name = ? WHERE user_id = ?";

    private static final String UPDATE_PASSWORD =
            "UPDATE users SET password = ? WHERE user_id = ?";

    private static final String SELECT_BY_ACCOUNT =
            "SELECT u.user_id, u.first_name, u.last_name, u.user_name, u.password "
                    + "FROM users u JOIN user_accounts_join j ON j.user_id = u.user_id "
                    + "WHERE j.account_id = ? ORDER BY u.user_id";

     private final JdbcQueryHelper db;

    public JdbcUserDao(JdbcConnectionManager connections) {
        this.db = new JdbcQueryHelper(connections);
    }


    @Override
    public User insert(User newUser) {
        return db.insertReturning("inserting user", INSERT, ps -> {
            ps.setString(1, newUser.getFirstName());
            ps.setString(2, newUser.getLastName()); // null -> SQL NULL
            ps.setString(3, newUser.getUserName());
            ps.setString(4, newUser.getPasswordHash());
        }, JdbcUserDao::mapRow);
    }

    @Override
    public Optional<User> findByUserName(String userName) {
        return db.queryOne("finding user by user name", SELECT_BY_USER_NAME,
                ps -> ps.setString(1, userName), JdbcUserDao::mapRow);
    }

    @Override
    public Optional<User> findById(Long userId) {
        return db.queryOne("finding user by id", SELECT_BY_ID,
                ps -> ps.setLong(1, userId), JdbcUserDao::mapRow);
    }

    @Override
    public List<User> findByAccountId(Long accountId) {
        return db.query("finding account owner", SELECT_BY_ACCOUNT,
                ps -> ps.setLong(1, accountId), JdbcUserDao::mapRow);
    }

    @Override
    public boolean updateProfile(Long userId, String firstName, String lastName, String userName) {
        return db.update("updating user profile", UPDATE_PROFILE, ps -> {
            ps.setString(1, firstName);
            ps.setString(2, lastName);
            ps.setString(3, userName);
            ps.setLong(4, userId);
        });
    }

    @Override
    public boolean updatePasswordHash(Long userId, String passwordHash) {
        return db.update("updating password", UPDATE_PASSWORD, ps -> {
            ps.setString(1, passwordHash);
            ps.setLong(2, userId);
        });
    }

    @Override
    public List<User> search(String firstName, String lastName, String userName, int limit) {
        if (limit <= 0) {
            throw new IllegalArgumentException("limit must be positive");
        }

        //build the WHERE clause from whichever criteria were supplied.
        StringBuilder sql = new StringBuilder("SELECT " + COLUMNS + " FROM users");
        List<String> patterns = new ArrayList<>();
        addCriterion(sql, patterns, "first_name", firstName);
        addCriterion(sql, patterns, "last_name", lastName);
        addCriterion(sql, patterns, "user_name", userName);
        sql.append(" ORDER BY last_name, first_name, user_id LIMIT ?");

        return db.query("searching users", sql.toString(), ps -> {
            int i = 1;
            for (String pattern : patterns) {
                ps.setString(i++, pattern);
            }
            ps.setInt(i, limit);
        }, JdbcUserDao::mapRow);
    }

    private static String escapeLike(String s) {
        return s.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }

    private static void addCriterion(StringBuilder sql, List<String> patterns,
                                     String column, String value) {
        if (value == null || value.isBlank()) {
            return;
        }
        sql.append(patterns.isEmpty() ? " WHERE " : " AND ")
           .append(column).append(" ILIKE ?");
        patterns.add("%" + escapeLike(value.trim()) + "%");
    }

    /** Maps the current row (columns in COLUMNS order) to a User. */
    private static User mapRow(ResultSet rs) throws SQLException {
        return new User(
                rs.getLong("user_id"),
                rs.getString("first_name"),
                rs.getString("last_name"), // may be null
                rs.getString("user_name"),
                rs.getString("password"));
    }

}
