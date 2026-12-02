package com.group14.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mindrot.jbcrypt.BCrypt;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import com.group14.dao.banking.EmployeeDao;
import com.group14.dao.banking.UserDao;
import com.group14.exception.AuthenticationException;
import com.group14.exception.DuplicateRecordException;
import com.group14.exception.ValidationException;
import com.group14.model.Employee;
import com.group14.model.User;
import com.group14.model.enums.Role;

@ExtendWith(MockitoExtension.class)
class AuthServiceTest {

    private static final String PASSWORD = "s3cret-password";
    private static final String HASH = BCrypt.hashpw(PASSWORD, BCrypt.gensalt(4));

    @Mock UserDao users;
    @Mock EmployeeDao employees;

    private AuthService auth;

    @BeforeEach
    void setUp() {
        auth = new AuthService(users, employees);
    }

    @Nested
    class Register {
        @Test
        void trimsInputHashesPasswordAndInserts() {
            when(users.findByUserName("ada")).thenReturn(Optional.empty());
            when(users.insert(any(User.class))).thenAnswer(inv -> inv.getArgument(0));

            auth.register("  Ada ", "  ", " ada ", PASSWORD);

            ArgumentCaptor<User> saved = ArgumentCaptor.forClass(User.class);
            verify(users).insert(saved.capture());
            User u = saved.getValue();
            assertEquals("Ada", u.getFirstName());
            assertNull(u.getLastName());
            assertEquals("ada", u.getUserName());
            assertNotEquals(PASSWORD, u.getPasswordHash());
            assertTrue(BCrypt.checkpw(PASSWORD, u.getPasswordHash()));
        }

        @Test
        void rejectsTakenUsername() {
            when(users.findByUserName("ada")).thenReturn(Optional.of(new User(1L, "Ada", null, "ada", HASH)));
            assertThrows(DuplicateRecordException.class, () -> auth.register("Ada", null, "ada", PASSWORD));
            verify(users, never()).insert(any());
        }

        @Test
        void rejectsInvalidInputBeforeHittingDatabase() {
            assertThrows(ValidationException.class, () -> auth.register(" ", null, "ada", PASSWORD));
            assertThrows(ValidationException.class, () -> auth.register("Ada", null, null, PASSWORD));
            assertThrows(ValidationException.class, () -> auth.register("Ada", null, "ada", "short"));
            verify(users, never()).findByUserName(any());
        }
    }

    @Nested
    class CustomerLogin {
        @Test
        void succeedsWithCorrectPassword() {
            when(users.findByUserName("ada")).thenReturn(Optional.of(new User(7L, "Ada", "L", "ada", HASH)));
            Session s = auth.login(" ada ", PASSWORD);
            assertEquals(7L, s.personId());
            assertEquals(Role.USER, s.role());
        }

        @Test
        void failsWithWrongPassword() {
            when(users.findByUserName("ada")).thenReturn(Optional.of(new User(7L, "Ada", "L", "ada", HASH)));
            assertThrows(AuthenticationException.class, () -> auth.login("ada", "wrong-password"));
        }

        @Test
        void failsForUnknownUser() {
            when(users.findByUserName("nobody")).thenReturn(Optional.empty());
            AuthenticationException e = assertThrows(AuthenticationException.class,
                    () -> auth.login("nobody", PASSWORD));
            assertEquals("Invalid username or password", e.getMessage());
        }

        @Test
        void failsForBlankCredentialsWithoutLookup() {
            assertThrows(AuthenticationException.class, () -> auth.login(" ", PASSWORD));
            assertThrows(AuthenticationException.class, () -> auth.login("ada", null));
            verify(users, never()).findByUserName(any());
        }

        @Test
        void doesNotLogEmployeesInAsCustomers() {
            when(users.findByUserName("grace")).thenReturn(Optional.empty());
            assertThrows(AuthenticationException.class, () -> auth.login("grace", PASSWORD));
            verify(employees, never()).findByUserName(any());
        }
    }

    @Nested
    class EmployeeLogin {
        @Test
        void succeedsWithCorrectPassword() {
            when(employees.findByUserName("grace"))
                    .thenReturn(Optional.of(new Employee(3L, "Grace", "H", "grace", HASH)));
            Session s = auth.loginEmployee("grace", PASSWORD);
            assertEquals(3L, s.personId());
            assertEquals(Role.EMPLOYEE, s.role());
        }

        @Test
        void failsWithWrongPassword() {
            when(employees.findByUserName("grace"))
                    .thenReturn(Optional.of(new Employee(3L, "Grace", "H", "grace", HASH)));
            assertThrows(AuthenticationException.class, () -> auth.loginEmployee("grace", "nope-nope"));
        }

        @Test
        void failsForUnknownEmployee() {
            when(employees.findByUserName("x")).thenReturn(Optional.empty());
            assertThrows(AuthenticationException.class, () -> auth.loginEmployee("x", PASSWORD));
        }

        @Test
        void failsForNonBcryptStoredPassword() {
            when(employees.findByUserName("grace"))
                    .thenReturn(Optional.of(new Employee(3L, "Grace", "H", "grace", PASSWORD)));
            assertThrows(AuthenticationException.class, () -> auth.loginEmployee("grace", PASSWORD));
        }
    }
}
