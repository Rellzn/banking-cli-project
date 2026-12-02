package com.group14.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;

import com.group14.model.enums.Role;

class PersonTest {

    @Test
    void fullNameIncludesLastNameWhenPresent() {
        assertEquals("Ada Lovelace", new User("Ada", "Lovelace", "ada", "hash").getFullName());
    }

    @Test
    void fullNameIsFirstNameWhenLastNameMissing() {
        assertEquals("Ada", new User("Ada", null, "ada", "hash").getFullName());
        assertEquals("Ada", new User("Ada", "  ", "ada", "hash").getFullName());
    }

    @Test
    void rolesMatchSubclass() {
        assertEquals(Role.USER, new User("a", null, "a", "h").getRole());
        assertEquals(Role.EMPLOYEE, new Employee("a", null, "a", "h").getRole());
    }

    @Test
    void idsAreExposedBySubclassGetters() {
        assertEquals(3L, new User(3L, "a", null, "a", "h").getUserId());
        assertEquals(4L, new Employee(4L, "a", null, "a", "h").getEmployeeId());
    }

    @Test
    void requiredFieldsMustNotBeNull() {
        assertThrows(NullPointerException.class, () -> new User(null, "b", "u", "h"));
        assertThrows(NullPointerException.class, () -> new User("a", "b", null, "h"));
        assertThrows(NullPointerException.class, () -> new User("a", "b", "u", null));
    }

    @Test
    void equalityIsByIdAndClass() {
        assertEquals(new User(1L, "a", null, "a", "h"), new User(1L, "b", null, "b", "h2"));
        assertNotEquals(new User(1L, "a", null, "a", "h"), new Employee(1L, "a", null, "a", "h"));
        assertNotEquals(new User("a", null, "a", "h"), new User("a", null, "a", "h"));
    }
}
