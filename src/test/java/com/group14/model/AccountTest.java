package com.group14.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;

import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import com.group14.exception.AccountStatusException;
import com.group14.exception.InsufficientFundsException;
import com.group14.exception.UnauthorizedException;
import com.group14.exception.ValidationException;
import com.group14.model.enums.AccountStatus;
import com.group14.model.enums.AccountType;

class AccountTest {

    private static Account account(String balance, AccountStatus status) {
        return new Account(1L, new BigDecimal(balance), AccountType.CHECKING, status, null, null);
    }

    private static void assertBalance(String expected, Account account) {
        assertEquals(0, new BigDecimal(expected).compareTo(account.getBalance()),
                () -> "expected balance " + expected + " but was " + account.getBalance());
    }

    @Nested
    class Construction {
        @Test
        void defaultConstructorCreatesEmptyActiveChecking() {
            Account a = new Account();
            assertBalance("0", a);
            assertEquals(AccountType.CHECKING, a.getAccountType());
            assertEquals(AccountStatus.ACTIVE, a.getStatus());
            assertTrue(a.isActive());
        }

        @Test
        void rejectsNegativeBalance() {
            assertThrows(ValidationException.class, () -> account("-0.01", AccountStatus.ACTIVE));
        }

        @Test
        void rejectsClosedAccountWithBalance() {
            assertThrows(ValidationException.class, () -> account("5", AccountStatus.CLOSED));
        }

        @Test
        void allowsClosedAccountWithZeroBalance() {
            assertEquals(AccountStatus.CLOSED, account("0", AccountStatus.CLOSED).getStatus());
        }

        @Test
        void rejectsNullBalanceOrStatus() {
            assertThrows(NullPointerException.class,
                    () -> new Account(1L, null, AccountType.SAVINGS, AccountStatus.ACTIVE, null, null));
            assertThrows(NullPointerException.class,
                    () -> new Account(1L, BigDecimal.ZERO, AccountType.SAVINGS, null, null, null));
        }
    }

    @Nested
    class Deposit {
        @Test
        void addsToBalanceAndSetsUpdatedAt() {
            Account a = account("10.00", AccountStatus.ACTIVE);
            a.deposit(new BigDecimal("2.50"));
            assertBalance("12.50", a);
            assertNotNull(a.getUpdatedAt());
        }

        @Test
        void rejectsZeroAndNegativeAmounts() {
            Account a = account("10", AccountStatus.ACTIVE);
            assertThrows(ValidationException.class, () -> a.deposit(BigDecimal.ZERO));
            assertThrows(ValidationException.class, () -> a.deposit(new BigDecimal("-1")));
            assertBalance("10", a);
        }

        @Test
        void rejectsMoreThanFourDecimalPlaces() {
            Account a = account("10", AccountStatus.ACTIVE);
            assertThrows(ValidationException.class, () -> a.deposit(new BigDecimal("0.00001")));
        }

        @Test
        void allowsTrailingZerosBeyondFourPlaces() {
            Account a = account("10", AccountStatus.ACTIVE);
            a.deposit(new BigDecimal("1.000000"));
            assertBalance("11", a);
        }

        @Test
        void rejectedOnFrozenAccount() {
            Account a = account("10", AccountStatus.FROZEN);
            assertThrows(UnauthorizedException.class, () -> a.deposit(BigDecimal.ONE));
            assertBalance("10", a);
        }
    }

    @Nested
    class Withdraw {
        @Test
        void subtractsFromBalance() {
            Account a = account("10", AccountStatus.ACTIVE);
            a.withdraw(new BigDecimal("3.25"));
            assertBalance("6.75", a);
        }

        @Test
        void canWithdrawEntireBalance() {
            Account a = account("10", AccountStatus.ACTIVE);
            a.withdraw(BigDecimal.TEN);
            assertBalance("0", a);
        }

        @Test
        void rejectsOverdraft() {
            Account a = account("10", AccountStatus.ACTIVE);
            assertThrows(InsufficientFundsException.class, () -> a.withdraw(new BigDecimal("10.0001")));
            assertBalance("10", a);
        }

        @Test
        void rejectedOnClosedAccount() {
            Account a = account("0", AccountStatus.CLOSED);
            assertThrows(UnauthorizedException.class, () -> a.withdraw(BigDecimal.ONE));
        }
    }

    @Nested
    class StatusChanges {
        @Test
        void freezeThenUnfreeze() {
            Account a = account("10", AccountStatus.ACTIVE);
            a.freeze();
            assertEquals(AccountStatus.FROZEN, a.getStatus());
            assertFalse(a.isActive());
            a.unfreeze();
            assertEquals(AccountStatus.ACTIVE, a.getStatus());
        }

        @Test
        void cannotFreezeNonActiveAccount() {
            assertThrows(UnauthorizedException.class, () -> account("10", AccountStatus.FROZEN).freeze());
        }

        @Test
        void cannotUnfreezeNonFrozenAccount() {
            assertThrows(AccountStatusException.class, () -> account("10", AccountStatus.ACTIVE).unfreeze());
        }

        @Test
        void closesEmptyActiveAccount() {
            Account a = account("0", AccountStatus.ACTIVE);
            a.close();
            assertEquals(AccountStatus.CLOSED, a.getStatus());
        }

        @Test
        void cannotCloseAccountWithBalance() {
            assertThrows(AccountStatusException.class, () -> account("0.01", AccountStatus.ACTIVE).close());
        }

        @Test
        void cannotCloseAlreadyClosedAccount() {
            assertThrows(AccountStatusException.class, () -> account("0", AccountStatus.CLOSED).close());
        }

        @Test
        void cannotCloseFrozenAccount() {
            assertThrows(UnauthorizedException.class, () -> account("0", AccountStatus.FROZEN).close());
        }
    }

    @Nested
    class Identity {
        @Test
        void equalWhenIdsMatch() {
            Account a = new Account(7L, BigDecimal.ONE, AccountType.CHECKING, AccountStatus.ACTIVE, null, null);
            Account b = new Account(7L, BigDecimal.TEN, AccountType.SAVINGS, AccountStatus.FROZEN, null, null);
            assertEquals(a, b);
            assertEquals(a.hashCode(), b.hashCode());
        }

        @Test
        void unsavedAccountsAreNeverEqual() {
            assertNotEquals(new Account(), new Account());
        }
    }
}
