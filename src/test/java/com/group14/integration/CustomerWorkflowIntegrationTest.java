package com.group14.integration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;

import com.group14.dao.banking.TransactionFilter;
import com.group14.exception.AccountStatusException;
import com.group14.exception.AuthenticationException;
import com.group14.exception.DuplicateRecordException;
import com.group14.exception.InsufficientFundsException;
import com.group14.exception.NotFoundException;
import com.group14.exception.UnauthorizedException;
import com.group14.exception.ValidationException;
import com.group14.integration.support.Integration;
import com.group14.integration.support.IntegrationEnvironment;
import com.group14.model.Account;
import com.group14.model.Transaction;
import com.group14.model.enums.AccountStatus;
import com.group14.model.enums.AccountType;
import com.group14.model.enums.TransactionType;
import com.group14.service.AccountService;
import com.group14.service.AuthService;
import com.group14.service.Session;
import com.group14.service.UserDataService;

/**
 * Customer features end to end through the real services and PostgreSQL: the services are
 * wired exactly as in ApplicationContext, and every check reads back what was committed.
 */
@Integration
class CustomerWorkflowIntegrationTest {

    private static final String PASSWORD = "correct-horse";

    private final IntegrationEnvironment env;
    private final AuthService auth;
    private final AccountService accounts;
    private final UserDataService users;

    CustomerWorkflowIntegrationTest(IntegrationEnvironment env) {
        this.env = env;
        this.auth = env.authService();
        this.accounts = env.accountService();
        this.users = env.userDataService();
    }

    private Session customer(String userName) {
        auth.register("First", "Last", userName, PASSWORD);
        return auth.login(userName, PASSWORD);
    }

    private BigDecimal storedBalance(long accountId) {
        return env.queryDecimal("SELECT balance FROM accounts WHERE account_id = " + accountId);
    }

    private long transactionCount() {
        return env.queryLong("SELECT count(*) FROM transactions");
    }

    private static void assertAmount(String expected, BigDecimal actual) {
        assertEquals(0, new BigDecimal(expected).compareTo(actual), "expected " + expected + " but was " + actual);
    }

    // ===================================================================== registration and login

    @Test
    void registeredCustomerCanLogInAndPasswordIsStoredHashed() {
        auth.register("  Grace ", " Hopper ", " grace ", PASSWORD);

        Session session = auth.login("grace", PASSWORD);
        assertTrue(session.isCustomer());
        assertEquals("Grace Hopper", session.fullName(), "names are trimmed before saving");

        String stored = env.userDao().findByUserName("grace").orElseThrow().getPasswordHash();
        assertTrue(stored.startsWith("$2"), "password must be stored as a BCrypt hash");
        assertTrue(!stored.contains(PASSWORD));
    }

    @Test
    void loginFailsForWrongPasswordUnknownUserAndEmployeeLoginOfACustomer() {
        customer("cust");

        assertThrows(AuthenticationException.class, () -> auth.login("cust", "wrong-password"));
        assertThrows(AuthenticationException.class, () -> auth.login("ghost", PASSWORD));
        assertThrows(AuthenticationException.class, () -> auth.loginEmployee("cust", PASSWORD),
                "customers are not employees");
    }

    @Test
    void userNamesAreUnique() {
        customer("dupe");
        assertThrows(DuplicateRecordException.class, () -> auth.register("Other", null, "dupe", PASSWORD));
        assertEquals(1, env.queryLong("SELECT count(*) FROM users"));
    }

    // ===================================================================== accounts and money

    @Test
    void fullBankingSessionKeepsBalancesAndHistoryInStep() {
        Session me = customer("saver");

        Account checking = accounts.openAccount(me, AccountType.CHECKING);
        Account savings = accounts.openAccount(me, AccountType.SAVINGS);
        assertEquals(List.of(checking.getAccountId(), savings.getAccountId()),
                accounts.getMyAccounts(me).stream().map(Account::getAccountId).toList());

        accounts.deposit(me, checking.getAccountId(), new BigDecimal("250.75"));
        accounts.withdraw(me, checking.getAccountId(), new BigDecimal("50.25"));
        Account afterTransfer = accounts.transfer(me, checking.getAccountId(), savings.getAccountId(),
                new BigDecimal("100"));

        assertAmount("100.50", afterTransfer.getBalance());
        assertAmount("100.50", storedBalance(checking.getAccountId()));
        assertAmount("100", storedBalance(savings.getAccountId()));
        assertAmount("100.50", accounts.getAccount(me, checking.getAccountId()).getBalance());

        List<Transaction> history = accounts.getHistory(me, checking.getAccountId());
        assertEquals(List.of(TransactionType.TRANSFER, TransactionType.WITHDRAWAL, TransactionType.DEPOSIT),
                history.stream().map(Transaction::getType).toList(), "newest first");
        assertEquals(1, accounts.getHistory(me, savings.getAccountId()).size(),
                "the incoming transfer shows up on the destination account");
        assertEquals(3, accounts.getHistory(me, TransactionFilter.builder().build()).size(),
                "all-accounts history lists the internal transfer once");
    }

    @Test
    void overdraftIsRejectedAndNothingIsWritten() {
        Session me = customer("broke");
        Account a = accounts.openAccount(me, AccountType.CHECKING);
        accounts.deposit(me, a.getAccountId(), new BigDecimal("10"));
        long before = transactionCount();

        assertThrows(InsufficientFundsException.class,
                () -> accounts.withdraw(me, a.getAccountId(), new BigDecimal("10.01")));

        assertAmount("10", storedBalance(a.getAccountId()));
        assertEquals(before, transactionCount());
    }

    @Test
    void failedTransferLeavesBothAccountsUntouched() {
        Session me = customer("mover");
        Account from = accounts.openAccount(me, AccountType.CHECKING);
        Account to = accounts.openAccount(me, AccountType.SAVINGS);
        accounts.deposit(me, from.getAccountId(), new BigDecimal("5"));
        long before = transactionCount();

        assertThrows(InsufficientFundsException.class,
                () -> accounts.transfer(me, from.getAccountId(), to.getAccountId(), new BigDecimal("6")));
        assertThrows(NotFoundException.class,
                () -> accounts.transfer(me, from.getAccountId(), 987654L, new BigDecimal("1")));

        assertAmount("5", storedBalance(from.getAccountId()));
        assertAmount("0", storedBalance(to.getAccountId()));
        assertEquals(before, transactionCount());
    }

    @Test
    void customerCanSendMoneyToSomeoneElsesAccountButNotTakeFromIt() {
        Session alice = customer("alice");
        Session bob = customer("bob");
        Account aliceAcct = accounts.openAccount(alice, AccountType.CHECKING);
        Account bobAcct = accounts.openAccount(bob, AccountType.CHECKING);
        accounts.deposit(alice, aliceAcct.getAccountId(), new BigDecimal("40"));
        accounts.deposit(bob, bobAcct.getAccountId(), new BigDecimal("40"));

        accounts.transfer(alice, aliceAcct.getAccountId(), bobAcct.getAccountId(), new BigDecimal("15"));

        assertAmount("25", storedBalance(aliceAcct.getAccountId()));
        assertAmount("55", storedBalance(bobAcct.getAccountId()));

        // Alice cannot see or move Bob's money; the account looks like it does not exist.
        assertThrows(NotFoundException.class, () -> accounts.getAccount(alice, bobAcct.getAccountId()));
        assertThrows(NotFoundException.class,
                () -> accounts.withdraw(alice, bobAcct.getAccountId(), BigDecimal.ONE));
        assertThrows(NotFoundException.class,
                () -> accounts.transfer(alice, bobAcct.getAccountId(), aliceAcct.getAccountId(), BigDecimal.ONE));
        assertThrows(NotFoundException.class, () -> accounts.getHistory(alice, bobAcct.getAccountId()));
        assertThrows(UnauthorizedException.class, () -> accounts.getHistory(alice,
                TransactionFilter.builder().userId(bob.personId()).build()));

        // Both see the transfer, from their own side.
        assertEquals(1, accounts.getHistoryWithAccount(alice, bobAcct.getAccountId()).size());
        assertEquals(1, accounts.getHistoryWithAccount(bob, aliceAcct.getAccountId()).size());
        assertEquals(2, accounts.getHistory(bob, TransactionFilter.builder().build()).size(),
                "Bob sees his deposit and the incoming transfer, not Alice's deposit");
    }

    @Test
    void historyFiltersWorkThroughTheService() {
        Session me = customer("filterer");
        Account a = accounts.openAccount(me, AccountType.CHECKING);
        accounts.deposit(me, a.getAccountId(), new BigDecimal("100"));
        accounts.deposit(me, a.getAccountId(), new BigDecimal("5"));
        accounts.withdraw(me, a.getAccountId(), new BigDecimal("20"));

        assertEquals(2, accounts.getHistory(me, TransactionFilter.builder()
                .accountId(a.getAccountId()).types(TransactionType.DEPOSIT).build()).size());
        assertEquals(2, accounts.getHistory(me, TransactionFilter.builder()
                .minAmount(new BigDecimal("20")).build()).size());
        assertEquals(1, accounts.getHistory(me, TransactionFilter.builder()
                .limit(1).offset(2).newestFirst(true).build()).size());
    }

    @Test
    void accountCanOnlyBeClosedWhenEmptyAndThenRejectsActivity() {
        Session me = customer("closer");
        Account a = accounts.openAccount(me, AccountType.SAVINGS);
        accounts.deposit(me, a.getAccountId(), new BigDecimal("1"));

        assertThrows(AccountStatusException.class, () -> accounts.closeAccount(me, a.getAccountId()));
        assertEquals("ACTIVE", status(a.getAccountId()));

        accounts.withdraw(me, a.getAccountId(), new BigDecimal("1"));
        Account closed = accounts.closeAccount(me, a.getAccountId());

        assertEquals(AccountStatus.CLOSED, closed.getStatus());
        assertEquals("CLOSED", status(a.getAccountId()));
        assertThrows(UnauthorizedException.class,
                () -> accounts.deposit(me, a.getAccountId(), BigDecimal.ONE), "closed accounts take no deposits");
        assertThrows(AccountStatusException.class, () -> accounts.closeAccount(me, a.getAccountId()));
    }

    @Test
    void invalidAmountsAreRejectedBeforeTouchingTheDatabase() {
        Session me = customer("careful");
        Account a = accounts.openAccount(me, AccountType.CHECKING);

        assertThrows(ValidationException.class, () -> accounts.deposit(me, a.getAccountId(), BigDecimal.ZERO));
        assertThrows(ValidationException.class,
                () -> accounts.deposit(me, a.getAccountId(), new BigDecimal("0.00001")));
        assertThrows(ValidationException.class,
                () -> accounts.transfer(me, a.getAccountId(), a.getAccountId(), BigDecimal.ONE));
        assertEquals(0, transactionCount());
    }

    @Test
    void customerSessionCannotUseEmployeeFeatures() {
        Session me = customer("nosy");
        Account a = accounts.openAccount(me, AccountType.CHECKING);

        assertThrows(UnauthorizedException.class, () -> accounts.lookupAccount(me, a.getAccountId()));
        assertThrows(UnauthorizedException.class, () -> accounts.freezeAccount(me, a.getAccountId(), "why"));
        assertThrows(UnauthorizedException.class, () -> users.searchCustomers(me, "x", null, null));
        assertThrows(UnauthorizedException.class, () -> accounts.openAccount(Session.emptySession(), AccountType.CHECKING));
    }

    // ===================================================================== profile

    @Test
    void profileChangesArePersistedAndTheNewUserNameIsUsedToLogIn() {
        Session me = customer("oldname");

        Session updated = users.updateProfile(me, "New", "", "newname");

        assertEquals("New", updated.fullName(), "blank last name is stored as none");
        assertEquals(new UserDataService.Profile("New", null, "newname"), users.getProfile(updated));
        assertThrows(AuthenticationException.class, () -> auth.login("oldname", PASSWORD));
        assertEquals(me.personId(), auth.login("newname", PASSWORD).personId());
    }

    @Test
    void renamingToATakenUserNameFails() {
        customer("first");
        Session second = customer("second");
        assertThrows(DuplicateRecordException.class, () -> users.updateProfile(second, "S", null, "first"));
        assertEquals("second", users.getProfile(second).userName());
    }

    @Test
    void passwordChangeTakesEffectForTheNextLogin() {
        Session me = customer("rotator");

        assertThrows(AuthenticationException.class, () -> users.changePassword(me, "not-my-password", "brand-new-pw"));
        assertThrows(ValidationException.class, () -> users.changePassword(me, PASSWORD, PASSWORD));

        users.changePassword(me, PASSWORD, "brand-new-pw");

        assertThrows(AuthenticationException.class, () -> auth.login("rotator", PASSWORD));
        assertEquals(me.personId(), auth.login("rotator", "brand-new-pw").personId());
    }

    // ===================================================================== concurrency

    @Test
    void concurrentDepositsAreAllApplied() throws Exception {
        Session me = customer("busy");
        Account a = accounts.openAccount(me, AccountType.CHECKING);
        int threads = 8;
        int perThread = 10;

        runConcurrently(threads, () -> {
            for (int i = 0; i < perThread; i++) {
                accounts.deposit(me, a.getAccountId(), new BigDecimal("1.25"));
            }
            return null;
        });

        assertAmount(new BigDecimal("1.25").multiply(BigDecimal.valueOf(threads * perThread)).toPlainString(),
                storedBalance(a.getAccountId()));
        assertEquals(threads * perThread, transactionCount());
    }

    @Test
    void opposingConcurrentTransfersDoNotDeadlockOrLoseMoney() throws Exception {
        Session me = customer("juggler");
        Account x = accounts.openAccount(me, AccountType.CHECKING);
        Account y = accounts.openAccount(me, AccountType.SAVINGS);
        accounts.deposit(me, x.getAccountId(), new BigDecimal("1000"));
        accounts.deposit(me, y.getAccountId(), new BigDecimal("1000"));

        List<Callable<Void>> work = new ArrayList<>();
        for (int t = 0; t < 6; t++) {
            boolean forward = t % 2 == 0;
            work.add(() -> {
                for (int i = 0; i < 10; i++) {
                    if (forward) {
                        accounts.transfer(me, x.getAccountId(), y.getAccountId(), new BigDecimal("3"));
                    } else {
                        accounts.transfer(me, y.getAccountId(), x.getAccountId(), new BigDecimal("2"));
                    }
                }
                return null;
            });
        }
        runAll(work);

        // 3 threads x 10 x 3 out of x, 3 threads x 10 x 2 into x
        assertAmount("970", storedBalance(x.getAccountId()));
        assertAmount("1030", storedBalance(y.getAccountId()));
        assertEquals(2 + 60, transactionCount());
    }

    private static void runConcurrently(int threads, Callable<Void> task) throws Exception {
        List<Callable<Void>> work = new ArrayList<>();
        for (int i = 0; i < threads; i++) {
            work.add(task);
        }
        runAll(work);
    }

    private static void runAll(List<Callable<Void>> work) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(work.size());
        try {
            List<Future<Void>> results = pool.invokeAll(work, 60, TimeUnit.SECONDS);
            for (Future<Void> f : results) {
                f.get(); // rethrows any failure, e.g. a deadlock reported by PostgreSQL
            }
        } finally {
            pool.shutdownNow();
        }
    }

    private String status(long accountId) {
        try (var conn = env.postgres().getConnection(); var st = conn.createStatement();
             var rs = st.executeQuery("SELECT status FROM accounts WHERE account_id = " + accountId)) {
            rs.next();
            return rs.getString(1);
        } catch (java.sql.SQLException e) {
            throw new IllegalStateException(e);
        }
    }
}
