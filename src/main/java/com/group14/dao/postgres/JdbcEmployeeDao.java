package com.group14.dao.postgres;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Optional;

import com.group14.dao.banking.EmployeeDao;
import com.group14.model.Employee;

public class JdbcEmployeeDao implements EmployeeDao {

    //prepared statements

    private static final String COLUMNS =
            "employee_id, first_name, last_name, user_name, password";

    private static final String INSERT =
            "INSERT INTO employees (first_name, last_name, user_name, password) "
                    + "VALUES (?, ?, ?, ?) RETURNING " + COLUMNS;

    private static final String SELECT_BY_USER_NAME =
            "SELECT " + COLUMNS + " FROM employees WHERE user_name = ?";

    private static final String SELECT_BY_ID =
            "SELECT " + COLUMNS + " FROM employees WHERE employee_id = ?";

    private final JdbcQueryHelper db;

    public JdbcEmployeeDao(JdbcConnectionManager connections) {
        this.db = new JdbcQueryHelper(connections);
    }

    @Override
    public Employee insert(Employee newEmployee) {
        return db.insertReturning("inserting employee", INSERT, ps -> {
            ps.setString(1, newEmployee.getFirstName());
            ps.setString(2, newEmployee.getLastName()); // null -> SQL NULL
            ps.setString(3, newEmployee.getUserName());
            ps.setString(4, newEmployee.getPasswordHash());
        }, JdbcEmployeeDao::mapRow);
    }

    @Override
    public Optional<Employee> findByUserName(String userName) {
        return db.queryOne("finding employee by user name", SELECT_BY_USER_NAME,
                ps -> ps.setString(1, userName), JdbcEmployeeDao::mapRow);
    }

    @Override
    public Optional<Employee> findById(Long employeeId) {
        return db.queryOne("finding employee by id", SELECT_BY_ID,
                ps -> ps.setLong(1, employeeId), JdbcEmployeeDao::mapRow);
    }

    /** Maps the current row (columns in COLUMNS order) to a Employee. */
    private static Employee mapRow(ResultSet rs) throws SQLException {
        return new Employee(
                rs.getLong("employee_id"),
                rs.getString("first_name"),
                rs.getString("last_name"), // may be null
                rs.getString("user_name"),
                rs.getString("password"));
    }

}
