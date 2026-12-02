package com.group14.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import com.group14.exception.UnauthorizedException;
import com.group14.model.Employee;
import com.group14.model.User;
import com.group14.model.enums.Role;

class SessionTest {

    private final Session customer = new Session(1L, "cust", "Cus Tomer", Role.USER);
    private final Session employee = new Session(2L, "emp", "Em Ployee", Role.EMPLOYEE);

    @Test
    void ofUserCopiesFields() {
        Session s = Session.of(new User(10L, "Ada", "Lovelace", "ada", "hash"));
        assertEquals(new Session(10L, "ada", "Ada Lovelace", Role.USER), s);
        assertTrue(s.isCustomer());
        assertFalse(s.isEmployee());
    }

    @Test
    void ofEmployeeCopiesFields() {
        Session s = Session.of(new Employee(20L, "Grace", null, "grace", "hash"));
        assertEquals(new Session(20L, "grace", "Grace", Role.EMPLOYEE), s);
        assertTrue(s.isEmployee());
        assertFalse(s.isCustomer());
    }

    @Test
    void requireCustomer() {
        assertSame(customer, Session.requireCustomer(customer));
        assertThrows(UnauthorizedException.class, () -> Session.requireCustomer(employee));
        assertThrows(UnauthorizedException.class, () -> Session.requireCustomer(null));
    }

    @Test
    void requireEmployee() {
        assertSame(employee, Session.requireEmployee(employee));
        assertThrows(UnauthorizedException.class, () -> Session.requireEmployee(customer));
        assertThrows(UnauthorizedException.class, () -> Session.requireEmployee(null));
    }
}
