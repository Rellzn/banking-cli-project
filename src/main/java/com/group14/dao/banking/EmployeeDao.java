package com.group14.dao.banking;

import java.util.Optional;

import com.group14.model.Employee;

public interface EmployeeDao {
    Employee insert(Employee newEmployee);

    Optional<Employee> findByUserName(String userName);

    Optional<Employee> findById(Long employeeId);
}