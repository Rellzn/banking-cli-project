package com.group14.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import com.group14.dao.banking.AccountDao;
import com.group14.dao.banking.TransactionDao;
import com.group14.dao.banking.TransactionFilter;
import com.group14.dao.banking.TransactionRunner;
import com.group14.exception.DataAccessException;
import com.group14.exception.InsufficientFundsException;
import com.group14.exception.NotFoundException;
import com.group14.exception.UnauthorizedException;
import com.group14.exception.ValidationException;
import com.group14.model.Account;
import com.group14.model.Transaction;
import com.group14.model.enums.AccountStatus;
import com.group14.model.enums.AccountType;
import com.group14.model.enums.Role;
import com.group14.model.enums.TransactionType;
import com.group14.model.mongo.logCategory;
import com.group14.model.mongo.noteCategory;

@ExtendWith(MockitoExtension.class)
class AccountServiceTest {

    private static final long CUSTOMER_ID = 1L;
    private static final long EMPLOYEE_ID = 900L;
    private static final Session CUSTOMER = new Session(CUSTOMER_ID, "cust", "Cus Tomer", Role.USER);
    private static final Session EMPLOYEE = new Session(EMPLOYEE_ID, "emp", "Em Ployee", Role.EMPLOYEE);

    @Mock AccountDao accounts;
    @Mock TransactionDao transactions;
    @Mock ActivityService activity;

    /** Runs the work inline, like a real transaction that always commits. */
    private final TransactionRunner tx = new TransactionRunner() {
        @Override
        public <T> T call(Supplier<T> work) {
            return work.get();
        }

        @Override
        public void run(Runnable work) {
            work.run();
        }
    };

    private AccountService service;

    @BeforeEach
    void setUp() {
        service = new AccountService(accounts, transactions, tx, activity);
    }

    private static Account account(long id, String balance) {
        return account(id, balance, AccountStatus.ACTIVE);
    }

    private static Account account(long id, String balance, AccountStatus status) {
        return new Account(id, new BigDecimal(balance), AccountType.CHECKING, status, null, null);
    }

    private static void assertBalance(String expected, Account a) {
        assertEquals(0, new BigDecimal(expected).compareTo(a.getBalance()),
                () -> "expected " + expected + " but was " + a.getBalance());
    }

    private void owns(long accountId) {
        when(accounts.isOwner(CUSTOMER_ID, accountId)).thenReturn(true);
    }

    private void lockable(Account... list) {
        for (Account a : list) {
            when(accounts.findByIdForUpdate(a.getAccountId())).thenReturn(Optional.of(a));
        }
    }

    @Nested
    class OpenAndClose {
        @Test
        void openAccountInsertsEmptyActiveAccountAndLinksOwner() {
            Account saved = account(10L, "0");
            when(accounts.insert(any())).thenReturn(saved);

            Account result = service.openAccount(CUSTOMER, AccountType.SAVINGS);

            assertSame(saved, result);
            ArgumentCaptor<Account> inserted = ArgumentCaptor.forClass(Account.class);
            verify(accounts).insert(inserted.capture());
            assertEquals(AccountType.SAVINGS, inserted.getValue().getAccountType());
            assertEquals(AccountStatus.ACTIVE, inserted.getValue().getStatus());
            assertBalance("0", inserted.getValue());
            verify(accounts).linkUserToAccount(CUSTOMER_ID, 10L);
        }

        @Test
        void openAccountRequiresType() {
            assertThrows(ValidationException.class, () -> service.openAccount(CUSTOMER, null));
            verifyNoInteractions(accounts);
        }

        @Test
        void openAccountRequiresCustomerSession() {
            assertThrows(UnauthorizedException.class, () -> service.openAccount(EMPLOYEE, AccountType.CHECKING));
            assertThrows(UnauthorizedException.class, () -> service.openAccount(null, AccountType.CHECKING));
        }

        @Test
        void closeAccountClosesAndSaves() {
            Account a = account(10L, "0");
            owns(10L);
            lockable(a);
            when(accounts.update(a)).thenReturn(true);

            Account result = service.closeAccount(CUSTOMER, 10L);

            assertEquals(AccountStatus.CLOSED, result.getStatus());
            verify(accounts).update(a);
        }

        @Test
        void closeAccountNotOwnedLooksLikeNotFound() {
            when(accounts.isOwner(CUSTOMER_ID, 10L)).thenReturn(false);
            assertThrows(NotFoundException.class, () -> service.closeAccount(CUSTOMER, 10L));
            verify(accounts, never()).findByIdForUpdate(anyLong());
        }

        @Test
        void failedUpdateBecomesDataAccessException() {
            Account a = account(10L, "0");
            owns(10L);
            lockable(a);
            when(accounts.update(a)).thenReturn(false);
            assertThrows(DataAccessException.class, () -> service.closeAccount(CUSTOMER, 10L));
        }
    }

    @Nested
    class Reads {
        @Test
        void getMyAccountsReturnsCustomersAccounts() {
            List<Account> mine = List.of(account(1L, "5"), account(2L, "6"));
            when(accounts.findByUserId(CUSTOMER_ID)).thenReturn(mine);
            assertEquals(mine, service.getMyAccounts(CUSTOMER));
        }

        @Test
        void getAccountRequiresOwnership() {
            when(accounts.isOwner(CUSTOMER_ID, 10L)).thenReturn(false);
            assertThrows(NotFoundException.class, () -> service.getAccount(CUSTOMER, 10L));
            verify(accounts, never()).findById(anyLong());
        }

        @Test
        void getAccountReturnsOwnedAccount() {
            Account a = account(10L, "5");
            owns(10L);
            when(accounts.findById(10L)).thenReturn(Optional.of(a));
            assertSame(a, service.getAccount(CUSTOMER, 10L));
        }
    }

    @Nested
    class DepositAndWithdraw {
        @Test
        void depositAddsFundsAndRecordsTransaction() {
            Account a = account(10L, "100");
            owns(10L);
            lockable(a);
            when(accounts.update(a)).thenReturn(true);

            Account result = service.deposit(CUSTOMER, 10L, new BigDecimal("25.50"));

            assertBalance("125.50", result);
            ArgumentCaptor<Transaction> entry = ArgumentCaptor.forClass(Transaction.class);
            verify(transactions).insert(entry.capture());
            assertEquals(TransactionType.DEPOSIT, entry.getValue().getType());
            assertEquals(10L, entry.getValue().getAccountId());
        }

        @Test
        void depositRejectsBadAmountsBeforeTouchingData() {
            assertThrows(ValidationException.class, () -> service.deposit(CUSTOMER, 10L, null));
            assertThrows(ValidationException.class, () -> service.deposit(CUSTOMER, 10L, BigDecimal.ZERO));
            assertThrows(ValidationException.class, () -> service.deposit(CUSTOMER, 10L, new BigDecimal("-3")));
            assertThrows(ValidationException.class, () -> service.deposit(CUSTOMER, 10L, new BigDecimal("1.23456")));
            verifyNoInteractions(accounts, transactions);
        }

        @Test
        void depositIntoAccountNotOwnedFails() {
            when(accounts.isOwner(CUSTOMER_ID, 10L)).thenReturn(false);
            assertThrows(NotFoundException.class, () -> service.deposit(CUSTOMER, 10L, BigDecimal.ONE));
            verifyNoInteractions(transactions);
        }

        @Test
        void depositFailsWhenAccountUpdateMissesRow() {
            Account a = account(10L, "100");
            owns(10L);
            lockable(a);
            when(accounts.update(a)).thenReturn(false);
            assertThrows(DataAccessException.class, () -> service.deposit(CUSTOMER, 10L, BigDecimal.ONE));
            verifyNoInteractions(transactions);
        }

        @Test
        void withdrawRemovesFundsAndRecordsTransaction() {
            Account a = account(10L, "100");
            owns(10L);
            lockable(a);
            when(accounts.update(a)).thenReturn(true);

            Account result = service.withdraw(CUSTOMER, 10L, new BigDecimal("40"));

            assertBalance("60", result);
            ArgumentCaptor<Transaction> entry = ArgumentCaptor.forClass(Transaction.class);
            verify(transactions).insert(entry.capture());
            assertEquals(TransactionType.WITHDRAWAL, entry.getValue().getType());
        }

        @Test
        void withdrawRejectsOverdraft() {
            Account a = account(10L, "5");
            owns(10L);
            lockable(a);
            assertThrows(InsufficientFundsException.class,
                    () -> service.withdraw(CUSTOMER, 10L, BigDecimal.TEN));
            verify(accounts, never()).update(any());
            verifyNoInteractions(transactions);
        }

        @Test
        void withdrawFromFrozenAccountFails() {
            Account a = account(10L, "50", AccountStatus.FROZEN);
            owns(10L);
            lockable(a);
            assertThrows(UnauthorizedException.class, () -> service.withdraw(CUSTOMER, 10L, BigDecimal.ONE));
            verify(accounts, never()).update(any());
        }

        @Test
        void missingAccountIsNotFound() {
            owns(10L);
            when(accounts.findByIdForUpdate(10L)).thenReturn(Optional.empty());
            assertThrows(NotFoundException.class, () -> service.withdraw(CUSTOMER, 10L, BigDecimal.ONE));
        }
    }

    @Nested
    class Transfer {
        @Test
        void movesFundsAndRecordsTransfer() {
            Account from = account(1L, "100");
            Account to = account(2L, "0");
            owns(1L);
            lockable(from, to);
            when(accounts.update(any())).thenReturn(true);

            Account result = service.transfer(CUSTOMER, 1L, 2L, new BigDecimal("30"));

            assertSame(from, result);
            assertBalance("70", from);
            assertBalance("30", to);
            ArgumentCaptor<Transaction> entry = ArgumentCaptor.forClass(Transaction.class);
            verify(transactions).insert(entry.capture());
            assertEquals(TransactionType.TRANSFER, entry.getValue().getType());
            assertEquals(1L, entry.getValue().getAccountId());
            assertEquals(Optional.of(2L), entry.getValue().getRelatedAccountId());
            assertEquals(false, entry.getValue().isEmployeeInitiated());
        }

        @Test
        void locksAccountsInIdOrderToAvoidDeadlock() {
            Account from = account(5L, "100");
            Account to = account(3L, "0");
            owns(5L);
            lockable(from, to);
            when(accounts.update(any())).thenReturn(true);

            service.transfer(CUSTOMER, 5L, 3L, BigDecimal.ONE);

            InOrder order = inOrder(accounts);
            order.verify(accounts).findByIdForUpdate(3L);
            order.verify(accounts).findByIdForUpdate(5L);
        }

        @Test
        void cannotTransferToSameAccount() {
            assertThrows(ValidationException.class, () -> service.transfer(CUSTOMER, 1L, 1L, BigDecimal.ONE));
            verifyNoInteractions(accounts, transactions);
        }

        @Test
        void mustOwnSourceAccount() {
            when(accounts.isOwner(CUSTOMER_ID, 1L)).thenReturn(false);
            assertThrows(NotFoundException.class, () -> service.transfer(CUSTOMER, 1L, 2L, BigDecimal.ONE));
            verify(accounts, never()).findByIdForUpdate(anyLong());
        }

        @Test
        void insufficientFundsChangesNothing() {
            Account from = account(1L, "5");
            Account to = account(2L, "0");
            owns(1L);
            lockable(from, to);

            assertThrows(InsufficientFundsException.class,
                    () -> service.transfer(CUSTOMER, 1L, 2L, BigDecimal.TEN));

            assertBalance("5", from);
            assertBalance("0", to);
            verify(accounts, never()).update(any());
            verifyNoInteractions(transactions);
        }

        @Test
        void cannotTransferIntoFrozenAccount() {
            Account from = account(1L, "50");
            Account to = account(2L, "0", AccountStatus.FROZEN);
            owns(1L);
            lockable(from, to);
            assertThrows(UnauthorizedException.class, () -> service.transfer(CUSTOMER, 1L, 2L, BigDecimal.ONE));
            verify(accounts, never()).update(any());
        }

        @Test
        void missingDestinationIsNotFound() {
            owns(1L);
            when(accounts.findByIdForUpdate(1L)).thenReturn(Optional.of(account(1L, "50")));
            when(accounts.findByIdForUpdate(2L)).thenReturn(Optional.empty());
            assertThrows(NotFoundException.class, () -> service.transfer(CUSTOMER, 1L, 2L, BigDecimal.ONE));
        }
    }

    @Nested
    class CustomerHistory {
        @Test
        void historyForOwnedAccount() {
            owns(10L);
            List<Transaction> rows = List.of(Transaction.transfer(10L, 11L, BigDecimal.ONE));
            when(transactions.find(any())).thenReturn(rows);

            assertEquals(rows, service.getHistory(CUSTOMER, 10L));

            ArgumentCaptor<TransactionFilter> f = ArgumentCaptor.forClass(TransactionFilter.class);
            verify(transactions).find(f.capture());
            assertEquals(Optional.of(10L), f.getValue().getAccountId());
        }

        @Test
        void historyForAccountNotOwnedFails() {
            when(accounts.isOwner(CUSTOMER_ID, 10L)).thenReturn(false);
            assertThrows(NotFoundException.class, () -> service.getHistory(CUSTOMER, 10L));
            verifyNoInteractions(transactions);
        }

        @Test
        void filterWithoutAccountIsScopedToCurrentUser() {
            TransactionFilter filter = TransactionFilter.builder().types(TransactionType.DEPOSIT).build();
            service.getHistory(CUSTOMER, filter);

            ArgumentCaptor<TransactionFilter> f = ArgumentCaptor.forClass(TransactionFilter.class);
            verify(transactions).find(f.capture());
            assertEquals(Optional.of(CUSTOMER_ID), f.getValue().getUserId());
            assertEquals(filter.getTypes(), f.getValue().getTypes());
        }

        @Test
        void cannotRequestAnotherUsersHistory() {
            TransactionFilter filter = TransactionFilter.builder().userId(CUSTOMER_ID + 1).build();
            assertThrows(UnauthorizedException.class, () -> service.getHistory(CUSTOMER, filter));
            verifyNoInteractions(transactions);
        }

        @Test
        void historyWithCounterpartyIsScopedToCurrentUser() {
            service.getHistoryWithAccount(CUSTOMER, 77L);

            ArgumentCaptor<TransactionFilter> f = ArgumentCaptor.forClass(TransactionFilter.class);
            verify(transactions).find(f.capture());
            assertEquals(Optional.of(77L), f.getValue().getCounterpartyAccountId());
            assertEquals(Optional.of(CUSTOMER_ID), f.getValue().getUserId());
        }

        @Test
        void employeesCannotUseCustomerHistory() {
            assertThrows(UnauthorizedException.class, () -> service.getHistory(EMPLOYEE, 10L));
        }
    }

    @Nested
    class EmployeeActions {
        @Test
        void freezeAccountFreezesSavesAndLogs() {
            Account a = account(10L, "50");
            lockable(a);
            when(accounts.update(a)).thenReturn(true);

            Account result = service.freezeAccount(EMPLOYEE, 10L, "  suspicious activity  ");

            assertEquals(AccountStatus.FROZEN, result.getStatus());
            verify(activity).recordAction(EMPLOYEE, 10L, logCategory.FROZEN,
                    noteCategory.ACCOUNT_STATUS, "suspicious activity");
        }

        @Test
        void freezeRequiresReason() {
            assertThrows(ValidationException.class, () -> service.freezeAccount(EMPLOYEE, 10L, "   "));
            assertThrows(ValidationException.class, () -> service.freezeAccount(EMPLOYEE, 10L, null));
            verifyNoInteractions(accounts, activity);
        }

        @Test
        void freezeRejectsOverlongReason() {
            assertThrows(ValidationException.class,
                    () -> service.freezeAccount(EMPLOYEE, 10L, "x".repeat(2001)));
            verifyNoInteractions(accounts, activity);
        }

        @Test
        void freezeRequiresEmployee() {
            assertThrows(UnauthorizedException.class, () -> service.freezeAccount(CUSTOMER, 10L, "reason"));
            verifyNoInteractions(accounts, activity);
        }

        @Test
        void failedFreezeIsNotLogged() {
            Account a = account(10L, "50", AccountStatus.FROZEN);
            lockable(a);
            assertThrows(UnauthorizedException.class, () -> service.freezeAccount(EMPLOYEE, 10L, "again"));
            verifyNoInteractions(activity);
        }

        @Test
        void unfreezeAccountReactivatesAndLogs() {
            Account a = account(10L, "50", AccountStatus.FROZEN);
            lockable(a);
            when(accounts.update(a)).thenReturn(true);

            Account result = service.unfreezeAccount(EMPLOYEE, 10L, "cleared");

            assertEquals(AccountStatus.ACTIVE, result.getStatus());
            verify(activity).recordAction(EMPLOYEE, 10L, logCategory.UNFROZEN,
                    noteCategory.ACCOUNT_STATUS, "cleared");
        }

        @Test
        void wireMovesFundsRecordsEmployeeAndLogs() {
            Account from = account(1L, "100");
            Account to = account(2L, "0");
            lockable(from, to);
            when(accounts.update(any())).thenReturn(true);

            service.wire(EMPLOYEE, 1L, 2L, new BigDecimal("60"), "customer request");

            assertBalance("40", from);
            assertBalance("60", to);
            ArgumentCaptor<Transaction> entry = ArgumentCaptor.forClass(Transaction.class);
            verify(transactions).insert(entry.capture());
            assertEquals(Optional.of(EMPLOYEE_ID), entry.getValue().getInitiatedByEmployeeId());
            verify(activity).recordAction(EMPLOYEE, 1L, logCategory.WIRE_TRANSFER,
                    noteCategory.GENERAL, "customer request");
        }

        @Test
        void wireRejectsOverlongMessageBeforeMovingMoney() {
            assertThrows(ValidationException.class,
                    () -> service.wire(EMPLOYEE, 1L, 2L, BigDecimal.ONE, "x".repeat(2001)));
            verifyNoInteractions(accounts, transactions, activity);
        }

        @Test
        void wireRequiresEmployee() {
            assertThrows(UnauthorizedException.class,
                    () -> service.wire(CUSTOMER, 1L, 2L, BigDecimal.ONE, null));
        }

        @Test
        void failedWireIsNotLogged() {
            lockable(account(1L, "1"), account(2L, "0"));
            assertThrows(InsufficientFundsException.class,
                    () -> service.wire(EMPLOYEE, 1L, 2L, BigDecimal.TEN, "note"));
            verify(activity, never()).recordAction(any(), anyLong(), any(), any(), anyString());
        }

        @Test
        void lookupAccountFindsAnyAccount() {
            Account a = account(10L, "5");
            when(accounts.findById(10L)).thenReturn(Optional.of(a));
            assertSame(a, service.lookupAccount(EMPLOYEE, 10L));
            verify(accounts, never()).isOwner(anyLong(), anyLong());
        }

        @Test
        void lookupAccountMissingIsNotFound() {
            when(accounts.findById(10L)).thenReturn(Optional.empty());
            assertThrows(NotFoundException.class, () -> service.lookupAccount(EMPLOYEE, 10L));
        }

        @Test
        void lookupAccountRequiresEmployee() {
            assertThrows(UnauthorizedException.class, () -> service.lookupAccount(CUSTOMER, 10L));
        }

        @Test
        void searchHistoryPassesFilterThrough() {
            TransactionFilter filter = TransactionFilter.builder().minAmount(BigDecimal.TEN).build();
            service.searchHistory(EMPLOYEE, filter);
            verify(transactions).find(filter);
        }

        @Test
        void getUserHistoryScopesToRequestedUser() {
            service.getUserHistory(EMPLOYEE, 55L);
            ArgumentCaptor<TransactionFilter> f = ArgumentCaptor.forClass(TransactionFilter.class);
            verify(transactions).find(f.capture());
            assertEquals(Optional.of(55L), f.getValue().getUserId());
        }

        @Test
        void getUserHistoryOverridesUserIdInFilter() {
            service.getUserHistory(EMPLOYEE, 55L, TransactionFilter.builder().userId(1L).build());
            verify(transactions).find(argThat(f -> f.getUserId().equals(Optional.of(55L))));
        }
    }
}
