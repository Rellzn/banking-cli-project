package com.group14.integration;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.sql.PreparedStatement;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.Test;

import com.group14.config.SchemaInitializer;
import com.group14.dao.banking.AccountDao;
import com.group14.dao.banking.TransactionDao;
import com.group14.dao.banking.TransactionFilter;
import com.group14.dao.banking.UserDao;
import com.group14.exception.AccountStatusException;
import com.group14.exception.DataAccessException;
import com.group14.exception.DuplicateRecordException;
import com.group14.exception.InsufficientFundsException;
import com.group14.exception.ValidationException;
import com.group14.integration.support.IntegrationEnvironment;
import com.group14.integration.support.Integration;
import com.group14.model.Account;
import com.group14.model.Employee;
import com.group14.model.Transaction;
import com.group14.model.User;
import com.group14.model.enums.AccountStatus;
import com.group14.model.enums.AccountType;
import com.group14.model.enums.TransactionType;

/** The JDBC DAOs, the transaction runner and the exception translator against a real PostgreSQL. */
@Integration
class PostgresDaoIntegrationTest {

    private final IntegrationEnvironment env;
    private final UserDao users;
    private final AccountDao accounts;
    private final TransactionDao transactions;

    PostgresDaoIntegrationTest(IntegrationEnvironment env) {
        this.env = env;
        this.users = env.userDao();
        this.accounts = env.accountDao();
        this.transactions = env.transactionDao();
    }

    private User user(String userName) {
        return users.insert(new User("First", "Last", userName, "hash"));
    }

    private Account account(String balance) {
        Account created = accounts.insert(new Account(null, new BigDecimal(balance),
                AccountType.CHECKING, AccountStatus.ACTIVE, null, null));
        return created;
    }

    private static boolean sameAmount(String expected, BigDecimal actual) {
        return new BigDecimal(expected).compareTo(actual) == 0;
    }

    // ===================================================================== schema

    @Test
    void schemaInitializerCanRunAgainOnAnExistingSchema() {
        user("keeper");
        assertDoesNotThrow(() -> new SchemaInitializer(env.postgres()).initialize());
        assertTrue(users.findByUserName("keeper").isPresent(), "re-running the schema must not drop data");
    }

    // ===================================================================== users and employees

    @Test
    void userRoundTripsThroughTheDatabase() {
        User saved = users.insert(new User("Ada", null, "ada", "hash-1"));

        assertNotNull(saved.getUserId());
        User found = users.findById(saved.getUserId()).orElseThrow();
        assertEquals("Ada", found.getFirstName());
        assertEquals(null, found.getLastName());
        assertEquals("hash-1", found.getPasswordHash());
        assertEquals(saved.getUserId(), users.findByUserName("ada").orElseThrow().getUserId());
        assertTrue(users.findByUserName("nobody").isEmpty());
    }

    @Test
    void duplicateUserNameIsTranslatedToDuplicateRecord() {
        user("taken");
        DuplicateRecordException e = assertThrows(DuplicateRecordException.class, () -> user("taken"));
        assertEquals("That username is already taken", e.getMessage());
    }

    @Test
    void profileAndPasswordUpdatesArePersisted() {
        User u = user("before");

        assertTrue(users.updateProfile(u.getUserId(), "New", "Name", "after"));
        assertTrue(users.updatePasswordHash(u.getUserId(), "new-hash"));

        User reloaded = users.findById(u.getUserId()).orElseThrow();
        assertEquals("New Name", reloaded.getFullName());
        assertEquals("after", reloaded.getUserName());
        assertEquals("new-hash", reloaded.getPasswordHash());
        assertFalse(users.updateProfile(999_999L, "X", null, "ghost"), "unknown id updates nothing");
    }

    @Test
    void searchIsCaseInsensitiveAndTreatsWildcardsLiterally() {
        users.insert(new User("Alice", "Smith", "alice_s", "h"));
        users.insert(new User("Alicia", "Smythe", "alicias", "h"));
        users.insert(new User("Bob", "Jones", "bob%", "h"));

        assertEquals(2, users.search("ALI", null, null, 20).size());
        assertEquals(List.of("alice_s"),
                users.search(null, null, "e_s", 20).stream().map(User::getUserName).toList(),
                "underscore must not act as a single-character wildcard");
        assertEquals(List.of("bob%"),
                users.search(null, null, "%", 20).stream().map(User::getUserName).toList(),
                "percent must not act as a wildcard");
        assertEquals(1, users.search("ali", "smi", null, 20).size(), "criteria are ANDed");
        assertEquals(1, users.search("ali", null, null, 1).size(), "limit is applied");
    }

    @Test
    void employeesAreStoredSeparatelyFromUsers() {
        Employee e = env.employeeDao().insert(new Employee("Erin", "Staff", "shared", "h"));
        user("shared"); // same user name is fine: separate table

        assertEquals(e.getEmployeeId(), env.employeeDao().findByUserName("shared").orElseThrow().getEmployeeId());
        assertEquals("Erin Staff", env.employeeDao().findById(e.getEmployeeId()).orElseThrow().getFullName());
        assertThrows(DuplicateRecordException.class,
                () -> env.employeeDao().insert(new Employee("Other", null, "shared", "h")));
    }

    // ===================================================================== accounts

    @Test
    void newAccountGetsDatabaseDefaults() {
        Account a = account("0");

        assertNotNull(a.getAccountId());
        assertNotNull(a.getCreatedAt());
        assertNotNull(a.getUpdatedAt());
        assertEquals(AccountStatus.ACTIVE, a.getStatus());
        assertTrue(sameAmount("0", a.getBalance()));
    }

    @Test
    void ownershipLinksCanBeAddedCheckedAndRemoved() {
        User owner = user("owner");
        User other = user("other");
        Account first = account("0");
        Account second = account("0");

        accounts.linkUserToAccount(owner.getUserId(), second.getAccountId());
        accounts.linkUserToAccount(owner.getUserId(), first.getAccountId());

        assertTrue(accounts.isOwner(owner.getUserId(), first.getAccountId()));
        assertFalse(accounts.isOwner(other.getUserId(), first.getAccountId()));
        assertEquals(List.of(first.getAccountId(), second.getAccountId()),
                accounts.findByUserId(owner.getUserId()).stream().map(Account::getAccountId).toList(),
                "accounts are listed in id order");
        assertEquals(List.of(owner.getUserId()),
                users.findByAccountId(first.getAccountId()).stream().map(User::getUserId).toList());

        assertThrows(DuplicateRecordException.class,
                () -> accounts.linkUserToAccount(owner.getUserId(), first.getAccountId()));

        assertTrue(accounts.unlinkUserFromAccount(owner.getUserId(), first.getAccountId()));
        assertFalse(accounts.unlinkUserFromAccount(owner.getUserId(), first.getAccountId()));
        assertFalse(accounts.isOwner(owner.getUserId(), first.getAccountId()));
    }

    @Test
    void linkingToAMissingAccountIsAForeignKeyError() {
        User u = user("dangling");
        assertThrows(DataAccessException.class, () -> accounts.linkUserToAccount(u.getUserId(), 424242L));
    }

    @Test
    void lockingAndUpdatingRequireATransaction() {
        Account a = account("10");

        assertThrows(IllegalStateException.class, () -> accounts.findByIdForUpdate(a.getAccountId()));
        assertThrows(IllegalStateException.class, () -> accounts.update(a));

        env.tx().run(() -> {
            Account locked = accounts.findByIdForUpdate(a.getAccountId()).orElseThrow();
            locked.deposit(new BigDecimal("2.5"));
            assertTrue(accounts.update(locked));
        });

        Account reloaded = accounts.findById(a.getAccountId()).orElseThrow();
        assertTrue(sameAmount("12.5", reloaded.getBalance()));
        assertTrue(!reloaded.getUpdatedAt().isBefore(a.getUpdatedAt()));
    }

    @Test
    void transactionRunnerRollsBackEverythingWhenTheWorkFails() {
        Account a = account("10");
        long before = env.queryLong("SELECT count(*) FROM transactions");

        assertThrows(IllegalStateException.class, () -> env.tx().run(() -> {
            Account locked = accounts.findByIdForUpdate(a.getAccountId()).orElseThrow();
            locked.deposit(new BigDecimal("5"));
            accounts.update(locked);
            transactions.insert(Transaction.deposit(a.getAccountId(), new BigDecimal("5")));
            throw new IllegalStateException("boom");
        }));

        assertTrue(sameAmount("10", accounts.findById(a.getAccountId()).orElseThrow().getBalance()));
        assertEquals(before, env.queryLong("SELECT count(*) FROM transactions"));
    }

    @Test
    void nestedTransactionsShareTheOuterCommitOrRollback() {
        Account a = account("0");

        assertThrows(IllegalStateException.class, () -> env.tx().run(() -> {
            env.tx().run(() -> transactions.insert(Transaction.deposit(a.getAccountId(), BigDecimal.ONE)));
            throw new IllegalStateException("outer fails after inner finished");
        }));

        assertTrue(transactions.find(TransactionFilter.forAccount(a.getAccountId())).isEmpty(),
                "inner work must roll back with the outer transaction");
    }

    // ===================================================================== database constraints -> exceptions

    @Test
    void negativeBalanceConstraintBecomesInsufficientFunds() {
        Account a = account("5");
        assertThrows(InsufficientFundsException.class, () -> rawUpdate(
                "UPDATE accounts SET balance = -1 WHERE account_id = ?", a.getAccountId()));
    }

    @Test
    void closingANonEmptyAccountConstraintBecomesAccountStatusError() {
        Account a = account("5");
        assertThrows(AccountStatusException.class, () -> rawUpdate(
                "UPDATE accounts SET status = 'CLOSED' WHERE account_id = ?", a.getAccountId()));
    }

    @Test
    void transferToTheSameAccountConstraintBecomesValidationError() {
        Account a = account("5");
        ValidationException e = assertThrows(ValidationException.class, () -> rawUpdate(
                "INSERT INTO transactions (account_id, transaction_type, quantity, related_account_id) "
                        + "VALUES (?, 'TRANSFER', 1, ?)", a.getAccountId(), a.getAccountId()));
        assertEquals("Cannot transfer to the same account", e.getMessage());
    }

    @Test
    void transferWithoutDestinationConstraintBecomesValidationError() {
        Account a = account("5");
        assertThrows(ValidationException.class, () -> rawUpdate(
                "INSERT INTO transactions (account_id, transaction_type, quantity) VALUES (?, 'TRANSFER', 1)",
                a.getAccountId()));
    }

    @Test
    void nonPositiveQuantityConstraintBecomesValidationError() {
        Account a = account("5");
        ValidationException e = assertThrows(ValidationException.class, () -> rawUpdate(
                "INSERT INTO transactions (account_id, transaction_type, quantity) VALUES (?, 'DEPOSIT', 0)",
                a.getAccountId()));
        assertEquals("Amount must be greater than zero", e.getMessage());
    }

    // ===================================================================== transactions

    @Test
    void transactionRoundTripKeepsNullableColumns() {
        Account a = account("0");
        Account b = account("0");
        Employee emp = env.createEmployee("Wade", null, "wade");

        Transaction dep = transactions.insert(Transaction.deposit(a.getAccountId(), new BigDecimal("1.2345")));
        Transaction wire = transactions.insert(Transaction.wire(a.getAccountId(), b.getAccountId(),
                new BigDecimal("3"), emp.getEmployeeId()));

        Transaction depRead = transactions.findById(dep.getTransactionId()).orElseThrow();
        assertEquals(TransactionType.DEPOSIT, depRead.getType());
        assertTrue(sameAmount("1.2345", depRead.getQuantity()));
        assertEquals(Optional.empty(), depRead.getRelatedAccountId());
        assertEquals(Optional.empty(), depRead.getInitiatedByEmployeeId());
        assertNotNull(depRead.getCreatedAt());

        Transaction wireRead = transactions.findById(wire.getTransactionId()).orElseThrow();
        assertEquals(Optional.of(b.getAccountId()), wireRead.getRelatedAccountId());
        assertEquals(Optional.of(emp.getEmployeeId()), wireRead.getInitiatedByEmployeeId());

        assertThrows(IllegalArgumentException.class, () -> transactions.insert(depRead),
                "an already-saved transaction cannot be inserted again");
    }

    @Test
    void transactionFiltersAreAppliedBySql() {
        User alice = user("alice");
        User bob = user("bob");
        Account a1 = account("0");
        Account a2 = account("0");
        Account b1 = account("0");
        accounts.linkUserToAccount(alice.getUserId(), a1.getAccountId());
        accounts.linkUserToAccount(alice.getUserId(), a2.getAccountId());
        accounts.linkUserToAccount(bob.getUserId(), b1.getAccountId());
        Employee emp = env.createEmployee("E", null, "emp");

        transactions.insert(Transaction.deposit(a1.getAccountId(), new BigDecimal("100")));
        transactions.insert(Transaction.withdrawal(a1.getAccountId(), new BigDecimal("10")));
        transactions.insert(Transaction.transfer(a1.getAccountId(), a2.getAccountId(), new BigDecimal("20")));
        transactions.insert(Transaction.transfer(a2.getAccountId(), b1.getAccountId(), new BigDecimal("5")));
        transactions.insert(Transaction.wire(b1.getAccountId(), a1.getAccountId(), new BigDecimal("1"), emp.getEmployeeId()));
        transactions.insert(Transaction.deposit(b1.getAccountId(), new BigDecimal("50")));

        // account scope includes both sides of a transfer
        assertEquals(4, transactions.find(TransactionFilter.forAccount(a1.getAccountId())).size());
        assertEquals(2, transactions.find(TransactionFilter.forAccount(a2.getAccountId())).size());

        // user scope covers all of a user's accounts, either side
        assertEquals(5, transactions.find(TransactionFilter.builder().userId(alice.getUserId()).build()).size());
        assertEquals(3, transactions.find(TransactionFilter.builder().userId(bob.getUserId()).build()).size());

        // counterparty narrows the scope to transactions between the two
        assertEquals(2, transactions.find(TransactionFilter.builder()
                .userId(alice.getUserId()).counterpartyAccountId(b1.getAccountId()).build()).size());

        assertEquals(3, transactions.find(TransactionFilter.builder()
                .types(TransactionType.TRANSFER).build()).size());
        assertEquals(3, transactions.find(TransactionFilter.builder()
                .types(TransactionType.DEPOSIT, TransactionType.WITHDRAWAL).build()).size());

        // amount bounds are inclusive: 10, 20 and 5 are in [5, 20]; 1, 50 and 100 are not
        assertEquals(List.of(10, 20, 5),
                transactions.find(TransactionFilter.builder()
                        .minAmount(new BigDecimal("5")).maxAmount(new BigDecimal("20"))
                        .newestFirst(false).build())
                        .stream().map(t -> t.getQuantity().intValueExact()).toList());

        assertEquals(1, transactions.find(TransactionFilter.builder().employeeInitiated(true).build()).size());
        assertEquals(5, transactions.find(TransactionFilter.builder().employeeInitiated(false).build()).size());
        assertEquals(1, transactions.find(TransactionFilter.builder()
                .initiatedByEmployeeId(emp.getEmployeeId()).build()).size());
    }

    @Test
    void transactionsArePagedAndOrdered() {
        Account a = account("0");
        for (int i = 1; i <= 7; i++) {
            transactions.insert(Transaction.deposit(a.getAccountId(), new BigDecimal(i)));
        }

        List<Long> newest = transactions.find(TransactionFilter.builder()
                .accountId(a.getAccountId()).limit(3).build())
                .stream().map(Transaction::getTransactionId).toList();
        List<Long> oldest = transactions.find(TransactionFilter.builder()
                .accountId(a.getAccountId()).limit(3).newestFirst(false).build())
                .stream().map(Transaction::getTransactionId).toList();
        List<Transaction> lastPage = transactions.find(TransactionFilter.builder()
                .accountId(a.getAccountId()).limit(3).offset(6).build());

        assertTrue(newest.get(0) > newest.get(1) && newest.get(1) > newest.get(2));
        assertTrue(oldest.get(0) < oldest.get(1) && oldest.get(1) < oldest.get(2));
        assertEquals(1, lastPage.size());
        assertEquals(oldest.get(0), lastPage.get(0).getTransactionId());
    }

    // ===================================================================== helpers

    /** Runs SQL through the application's connection manager, so failures go through the real translator. */
    private void rawUpdate(String sql, long... params) {
        env.connections().execute("test statement", conn -> {
            try (PreparedStatement ps = conn.prepareStatement(sql)) {
                for (int i = 0; i < params.length; i++) {
                    ps.setLong(i + 1, params[i]);
                }
                return ps.executeUpdate();
            }
        });
    }
}
