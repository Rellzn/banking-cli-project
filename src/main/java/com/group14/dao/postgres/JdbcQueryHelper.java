package com.group14.dao.postgres;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;


final class JdbcQueryHelper {

    @FunctionalInterface
    interface Binder {
        void bind(PreparedStatement ps) throws SQLException;
    }

    //Maps the current row of a ResultSet to an object. Do not call rs.next() inside
    @FunctionalInterface
    interface RowMapper<T> {
        T map(ResultSet rs) throws SQLException;
    }

    private final JdbcConnectionManager connections;

    JdbcQueryHelper(JdbcConnectionManager connections) {
        this.connections = connections;
    }

    /** Runs a SELECT and maps every row. */
    <T> List<T> query(String operation, String sql, Binder binder, RowMapper<T> mapper) {
        return connections.execute(operation, conn -> {
            try (PreparedStatement ps = conn.prepareStatement(sql)) {
                binder.bind(ps);
                try (ResultSet rs = ps.executeQuery()) {
                    List<T> rows = new ArrayList<>();
                    while (rs.next()) {
                        rows.add(mapper.map(rs));
                    }
                    return rows;
                }
            }
        });
    }

    /** Runs a SELECT and maps the first row, if any. */
    <T> Optional<T> queryOne(String operation, String sql, Binder binder, RowMapper<T> mapper) {
        return connections.execute(operation, conn -> {
            try (PreparedStatement ps = conn.prepareStatement(sql)) {
                binder.bind(ps);
                try (ResultSet rs = ps.executeQuery()) {
                    return rs.next() ? Optional.of(mapper.map(rs)) : Optional.<T>empty();
                }
            }
        });
    }

    //True if the SELECT returns at least one row (for example "SELECT 1 ... WHERE ...").
    boolean exists(String operation, String sql, Binder binder) {
        return connections.execute(operation, conn -> {
            try (PreparedStatement ps = conn.prepareStatement(sql)) {
                binder.bind(ps);
                try (ResultSet rs = ps.executeQuery()) {
                    return rs.next();
                }
            }
        });
    }

    //Runs an INSERT, UPDATE, or DELETE. Returns true if at least one row was affected.
    boolean update(String operation, String sql, Binder binder) {
        return connections.execute(operation, conn -> {
            try (PreparedStatement ps = conn.prepareStatement(sql)) {
                binder.bind(ps);
                return ps.executeUpdate() > 0;
            }
        });
    }

    /**
     * Runs an INSERT ... RETURNING ... that must produce exactly one row, and maps it.
     * Returning every column lets the caller get back the stored values (generated ID,
     * timestamps) rather than what it sent.
     */
    <T> T insertReturning(String operation, String sql, Binder binder, RowMapper<T> mapper) {
        return connections.execute(operation, conn -> {
            try (PreparedStatement ps = conn.prepareStatement(sql)) {
                binder.bind(ps);
                try (ResultSet rs = ps.executeQuery()) {
                    if (!rs.next()) {
                        throw new SQLException("INSERT ... RETURNING produced no row");
                    }
                    return mapper.map(rs);
                }
            }
        });
    }
}
