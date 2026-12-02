package com.group14.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mindrot.jbcrypt.BCrypt;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import com.group14.dao.banking.AccountDao;
import com.group14.dao.banking.UserDao;
import com.group14.exception.AuthenticationException;
import com.group14.exception.NotFoundException;
import com.group14.exception.UnauthorizedException;
import com.group14.exception.ValidationException;
import com.group14.model.Account;
import com.group14.model.User;
import com.group14.model.enums.AccountStatus;
import com.group14.model.enums.AccountType;
import com.group14.model.enums.Role;
import com.group14.service.UserDataService.CustomerSummary;
import com.group14.service.UserDataService.Profile;

@ExtendWith(MockitoExtension.class)
class UserDataServiceTest {

    private static final long USER_ID = 1L;
    private static final String PASSWORD = "current-password";
    private static final String HASH = BCrypt.hashpw(PASSWORD, BCrypt.gensalt(4));
    private static final Session CUSTOMER = new Session(USER_ID, "ada", "Ada Lovelace", Role.USER);
    private static final Session EMPLOYEE = new Session(900L, "emp", "Em Ployee", Role.EMPLOYEE);

    @Mock UserDao users;
    @Mock AccountDao accounts;

    private UserDataService service;

    @BeforeEach
    void setUp() {
        service = new UserDataService(users, accounts);
    }

    private void userExists(User user) {
        when(users.findById(user.getUserId())).thenReturn(Optional.of(user));
    }

    @Nested
    class Profiles {
        @Test
        void getProfileReturnsStoredFields() {
            userExists(new User(USER_ID, "Ada", "Lovelace", "ada", HASH));
            assertEquals(new Profile("Ada", "Lovelace", "ada"), service.getProfile(CUSTOMER));
        }

        @Test
        void getProfileForMissingUserIsNotFound() {
            when(users.findById(USER_ID)).thenReturn(Optional.empty());
            assertThrows(NotFoundException.class, () -> service.getProfile(CUSTOMER));
        }

        @Test
        void getProfileRequiresCustomer() {
            assertThrows(UnauthorizedException.class, () -> service.getProfile(EMPLOYEE));
        }

        @Test
        void updateProfileTrimsAndReturnsRefreshedSession() {
            when(users.updateProfile(USER_ID, "Augusta", null, "augusta")).thenReturn(true);
            userExists(new User(USER_ID, "Augusta", null, "augusta", HASH));

            Session updated = service.updateProfile(CUSTOMER, " Augusta ", "  ", " augusta ");

            assertEquals("augusta", updated.userName());
            assertEquals("Augusta", updated.fullName());
        }

        @Test
        void updateProfileValidatesInput() {
            assertThrows(ValidationException.class, () -> service.updateProfile(CUSTOMER, "", "x", "ada"));
            assertThrows(ValidationException.class, () -> service.updateProfile(CUSTOMER, "Ada", "x", null));
            verifyNoInteractions(users);
        }

        @Test
        void updateProfileForMissingUserIsNotFound() {
            when(users.updateProfile(eq(USER_ID), anyString(), isNull(), anyString())).thenReturn(false);
            assertThrows(NotFoundException.class, () -> service.updateProfile(CUSTOMER, "Ada", null, "ada"));
        }
    }

    @Nested
    class ChangePassword {
        @Test
        void storesNewBcryptHash() {
            userExists(new User(USER_ID, "Ada", null, "ada", HASH));

            service.changePassword(CUSTOMER, PASSWORD, "brand-new-password");

            ArgumentCaptor<String> newHash = ArgumentCaptor.forClass(String.class);
            verify(users).updatePasswordHash(eq(USER_ID), newHash.capture());
            assertTrue(BCrypt.checkpw("brand-new-password", newHash.getValue()));
        }

        @Test
        void rejectsWrongCurrentPassword() {
            userExists(new User(USER_ID, "Ada", null, "ada", HASH));
            assertThrows(AuthenticationException.class,
                    () -> service.changePassword(CUSTOMER, "not-my-password", "brand-new-password"));
            verify(users, never()).updatePasswordHash(anyLong(), anyString());
        }

        @Test
        void rejectsWeakNewPassword() {
            userExists(new User(USER_ID, "Ada", null, "ada", HASH));
            assertThrows(ValidationException.class, () -> service.changePassword(CUSTOMER, PASSWORD, "short"));
            verify(users, never()).updatePasswordHash(anyLong(), anyString());
        }

        @Test
        void rejectsReusingCurrentPassword() {
            userExists(new User(USER_ID, "Ada", null, "ada", HASH));
            assertThrows(ValidationException.class, () -> service.changePassword(CUSTOMER, PASSWORD, PASSWORD));
            verify(users, never()).updatePasswordHash(anyLong(), anyString());
        }
    }

    @Nested
    class EmployeeLookups {
        @Test
        void searchCustomersMapsToSummaries() {
            when(users.search(eq("Ada"), isNull(), isNull(), anyInt()))
                    .thenReturn(List.of(new User(1L, "Ada", "Lovelace", "ada", HASH)));

            List<CustomerSummary> result = service.searchCustomers(EMPLOYEE, "Ada", null, null);

            assertEquals(List.of(new CustomerSummary(1L, "ada", "Ada Lovelace")), result);
        }

        @Test
        void searchCustomersPassesLimitOfTwenty() {
            service.searchCustomers(EMPLOYEE, null, null, "ad");
            verify(users).search(null, null, "ad", 20);
        }

        @Test
        void searchCustomersRequiresATerm() {
            assertThrows(ValidationException.class, () -> service.searchCustomers(EMPLOYEE, " ", null, ""));
            verifyNoInteractions(users);
        }

        @Test
        void searchCustomersRequiresEmployee() {
            assertThrows(UnauthorizedException.class, () -> service.searchCustomers(CUSTOMER, "Ada", null, null));
        }

        @Test
        void getCustomerAccountsReturnsAccountsOfExistingCustomer() {
            userExists(new User(5L, "Bob", null, "bob", HASH));
            List<Account> list = List.of(
                    new Account(9L, BigDecimal.ONE, AccountType.SAVINGS, AccountStatus.ACTIVE, null, null));
            when(accounts.findByUserId(5L)).thenReturn(list);
            assertEquals(list, service.getCustomerAccounts(EMPLOYEE, 5L));
        }

        @Test
        void getCustomerAccountsForUnknownCustomerIsNotFound() {
            when(users.findById(5L)).thenReturn(Optional.empty());
            assertThrows(NotFoundException.class, () -> service.getCustomerAccounts(EMPLOYEE, 5L));
            verifyNoInteractions(accounts);
        }

        @Test
        void getAccountOwnersMapsToSummaries() {
            when(accounts.findById(9L)).thenReturn(Optional.of(
                    new Account(9L, BigDecimal.ONE, AccountType.SAVINGS, AccountStatus.ACTIVE, null, null)));
            when(users.findByAccountId(9L)).thenReturn(List.of(
                    new User(1L, "Ada", null, "ada", HASH), new User(2L, "Bob", "B", "bob", HASH)));

            assertEquals(List.of(new CustomerSummary(1L, "ada", "Ada"), new CustomerSummary(2L, "bob", "Bob B")),
                    service.getAccountOwners(EMPLOYEE, 9L));
        }

        @Test
        void getAccountOwnersForUnknownAccountIsNotFound() {
            when(accounts.findById(9L)).thenReturn(Optional.empty());
            assertThrows(NotFoundException.class, () -> service.getAccountOwners(EMPLOYEE, 9L));
            verify(users, never()).findByAccountId(any());
        }
    }
}
