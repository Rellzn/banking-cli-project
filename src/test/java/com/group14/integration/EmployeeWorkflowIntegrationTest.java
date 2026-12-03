package com.group14.integration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.group14.dao.banking.TransactionFilter;
import com.group14.exception.AccountStatusException;
import com.group14.exception.AuthenticationException;
import com.group14.exception.InsufficientFundsException;
import com.group14.exception.NotFoundException;
import com.group14.exception.UnauthorizedException;
import com.group14.exception.ValidationException;
import com.group14.integration.support.Integration;
import com.group14.integration.support.IntegrationEnvironment;
import com.group14.integration.support.RequiresMongo;
import com.group14.model.Account;
import com.group14.model.Transaction;
import com.group14.model.enums.AccountStatus;
import com.group14.model.enums.AccountType;
import com.group14.model.mongo.accountNote;
import com.group14.model.mongo.activityLogEntry;
import com.group14.model.mongo.logCategory;
import com.group14.model.mongo.noteCategory;
import com.group14.service.AccountService;
import com.group14.service.ActivityService;
import com.group14.service.AuthService;
import com.group14.service.Session;
import com.group14.service.UserDataService;
import com.group14.service.UserDataService.CustomerSummary;

/**
 * Employee features end to end: PostgreSQL holds the money, MongoDB holds the notes and the
 * activity log, and these tests check that the two stay consistent.
 */
@Integration
@RequiresMongo
class EmployeeWorkflowIntegrationTest {

    private static final String PASSWORD = "customer-pass";

    private final IntegrationEnvironment env;
    private final AuthService auth;
    private final AccountService accounts;
    private final ActivityService activity;
    private final UserDataService users;

    private Session employee;
    private Session customer;
    private Account checking;

    EmployeeWorkflowIntegrationTest(IntegrationEnvironment env) {
        this.env = env;
        this.auth = env.authService();
        this.accounts = env.accountService();
        this.activity = env.activityService();
        this.users = env.userDataService();
    }

    @BeforeEach
    void seed() {
        env.createEmployee("Erin", "Teller", "erin");
        employee = auth.loginEmployee("erin", IntegrationEnvironment.EMPLOYEE_PASSWORD);

        auth.register("Carl", "Customer", "carl", PASSWORD);
        customer = auth.login("carl", PASSWORD);
        checking = accounts.openAccount(customer, AccountType.CHECKING);
        accounts.deposit(customer, checking.getAccountId(), new BigDecimal("500"));
    }

    private List<logCategory> myLog() {
        return activity.getMyActivity(employee, 50).stream().map(activityLogEntry::getLogCategory).toList();
    }

    private static void assertAmount(String expected, BigDecimal actual) {
        assertEquals(0, new BigDecimal(expected).compareTo(actual), "expected " + expected + " but was " + actual);
    }

    // ===================================================================== login

    @Test
    void employeeLogsInSeparatelyFromCustomers() {
        assertTrue(employee.isEmployee());
        assertEquals("Erin Teller", employee.fullName());
        assertThrows(AuthenticationException.class,
                () -> auth.login("erin", IntegrationEnvironment.EMPLOYEE_PASSWORD), "employees are not customers");
        assertThrows(AuthenticationException.class, () -> auth.loginEmployee("erin", "wrong-password"));
    }

    // ===================================================================== freeze / unfreeze

    @Test
    void freezingBlocksTheCustomerAndShowsThemTheReason() {
        Account frozen = accounts.freezeAccount(employee, checking.getAccountId(), "  Suspected card theft  ");

        assertEquals(AccountStatus.FROZEN, frozen.getStatus());
        assertEquals(AccountStatus.FROZEN, accounts.lookupAccount(employee, checking.getAccountId()).getStatus());

        assertThrows(UnauthorizedException.class,
                () -> accounts.withdraw(customer, checking.getAccountId(), BigDecimal.ONE));
        assertThrows(UnauthorizedException.class,
                () -> accounts.deposit(customer, checking.getAccountId(), BigDecimal.ONE));
        assertAmount("500", accounts.getAccount(customer, checking.getAccountId()).getBalance());

        accountNote reason = activity.getAccountStatusNote(customer, checking.getAccountId());
        assertEquals("Suspected card theft", reason.getContent(), "the reason is trimmed and visible to the customer");
        assertEquals(employee.personId(), reason.getEmployeeId());
        assertEquals(List.of("FROZEN"), reason.getTags());

        assertEquals(List.of(logCategory.FROZEN), myLog());
    }

    @Test
    void unfreezingRestoresServiceAndTheLatestStatusNoteWins() throws InterruptedException {
        accounts.freezeAccount(employee, checking.getAccountId(), "Verifying identity");
        Thread.sleep(5); // notes are ordered by their millisecond timestamp
        Account active = accounts.unfreezeAccount(employee, checking.getAccountId(), "Identity verified");

        assertEquals(AccountStatus.ACTIVE, active.getStatus());
        accounts.withdraw(customer, checking.getAccountId(), new BigDecimal("100"));
        assertAmount("400", accounts.getAccount(customer, checking.getAccountId()).getBalance());

        assertEquals("Identity verified",
                activity.getAccountStatusNote(customer, checking.getAccountId()).getContent());
        assertEquals(List.of(logCategory.UNFROZEN, logCategory.FROZEN), myLog());
    }

    @Test
    void invalidStatusChangesWriteNothingToMongo() {
        assertThrows(AccountStatusException.class,
                () -> accounts.unfreezeAccount(employee, checking.getAccountId(), "not frozen"));
        assertThrows(ValidationException.class,
                () -> accounts.freezeAccount(employee, checking.getAccountId(), "   "));
        assertThrows(NotFoundException.class, () -> accounts.freezeAccount(employee, 777777L, "no such account"));

        assertEquals(AccountStatus.ACTIVE, accounts.lookupAccount(employee, checking.getAccountId()).getStatus());
        assertTrue(activity.getNotes(employee, checking.getAccountId(), 50).isEmpty());
        assertTrue(myLog().isEmpty(), "failed actions must not be logged");
    }

    // ===================================================================== wires

    @Test
    void wireMovesMoneyRecordsTheEmployeeAndLogsIt() {
        auth.register("Dana", null, "dana", PASSWORD);
        Session dana = auth.login("dana", PASSWORD);
        Account danaAcct = accounts.openAccount(dana, AccountType.SAVINGS);

        Account from = accounts.wire(employee, checking.getAccountId(), danaAcct.getAccountId(),
                new BigDecimal("125.5"), "Court-ordered transfer");

        assertAmount("374.5", from.getBalance());
        assertAmount("125.5", accounts.getAccount(dana, danaAcct.getAccountId()).getBalance());

        List<Transaction> wires = accounts.searchHistory(employee,
                TransactionFilter.builder().employeeInitiated(true).build());
        assertEquals(1, wires.size());
        assertEquals(Optional.of(employee.personId()), wires.get(0).getInitiatedByEmployeeId());
        assertEquals(Optional.of(danaAcct.getAccountId()), wires.get(0).getRelatedAccountId());

        assertEquals(1, accounts.getHistory(dana, danaAcct.getAccountId()).size(),
                "the receiving customer sees the wire in their history");

        List<accountNote> notes = activity.getNotes(employee, checking.getAccountId(), 50);
        assertEquals(1, notes.size());
        assertEquals("Court-ordered transfer", notes.get(0).getContent());
        assertEquals(noteCategory.GENERAL, notes.get(0).getCategory());
        assertEquals(List.of(logCategory.WIRE_TRANSFER), myLog());
    }

    @Test
    void wireWithoutMessageIsLoggedButAddsNoNote() {
        auth.register("Eve", null, "eve", PASSWORD);
        Account eveAcct = accounts.openAccount(auth.login("eve", PASSWORD), AccountType.CHECKING);

        accounts.wire(employee, checking.getAccountId(), eveAcct.getAccountId(), BigDecimal.TEN, "");

        assertTrue(activity.getNotes(employee, checking.getAccountId(), 50).isEmpty());
        assertEquals(List.of(logCategory.WIRE_TRANSFER), myLog());
    }

    @Test
    void failedWireChangesNoBalancesAndIsNotLogged() {
        auth.register("Fay", null, "fay", PASSWORD);
        Account fayAcct = accounts.openAccount(auth.login("fay", PASSWORD), AccountType.CHECKING);

        assertThrows(InsufficientFundsException.class, () -> accounts.wire(employee,
                checking.getAccountId(), fayAcct.getAccountId(), new BigDecimal("500.01"), "too much"));

        accounts.freezeAccount(employee, fayAcct.getAccountId(), "Hold");
        assertThrows(UnauthorizedException.class, () -> accounts.wire(employee,
                checking.getAccountId(), fayAcct.getAccountId(), BigDecimal.ONE, "into a frozen account"));

        assertAmount("500", accounts.lookupAccount(employee, checking.getAccountId()).getBalance());
        assertAmount("0", accounts.lookupAccount(employee, fayAcct.getAccountId()).getBalance());
        assertTrue(accounts.searchHistory(employee, TransactionFilter.builder().employeeInitiated(true).build()).isEmpty());
        assertEquals(List.of(logCategory.FROZEN), myLog(), "only the freeze happened");
    }

    // ===================================================================== notes

    @Test
    void notesAreSavedForExistingAccountsAndLogged() {
        accountNote saved = activity.addNote(employee, checking.getAccountId(), noteCategory.CUSTOMER_CONTACT,
                " Called about card ", List.of("phone"));

        assertEquals("Called about card", saved.getContent());
        assertEquals(List.of(saved), activity.getNotes(employee, checking.getAccountId(), 10));
        assertEquals(List.of(logCategory.NOTE_ADDED), myLog());

        assertThrows(NotFoundException.class,
                () -> activity.addNote(employee, 999999L, noteCategory.GENERAL, "ghost", List.of()));
        assertThrows(ValidationException.class,
                () -> activity.addNote(employee, checking.getAccountId(), noteCategory.GENERAL, "x".repeat(2001), List.of()));
        assertThrows(UnauthorizedException.class,
                () -> activity.getNotes(customer, checking.getAccountId(), 10), "notes are employee-only");
        assertEquals(1, env.noteDao().countByAccountId(checking.getAccountId()));
    }

    @Test
    void activityLogIsPerEmployee() {
        env.createEmployee("Other", null, "other");
        Session other = auth.loginEmployee("other", IntegrationEnvironment.EMPLOYEE_PASSWORD);

        activity.addNote(other, checking.getAccountId(), noteCategory.GENERAL, "from other", List.of());
        accounts.freezeAccount(employee, checking.getAccountId(), "mine");

        assertEquals(List.of(logCategory.FROZEN), myLog());
        assertEquals(List.of(logCategory.NOTE_ADDED),
                activity.getMyActivity(other, 50).stream().map(activityLogEntry::getLogCategory).toList());
    }

    // ===================================================================== customer lookups

    @Test
    void employeeCanFindCustomersAndTheirAccountsAndHistory() {
        Account savings = accounts.openAccount(customer, AccountType.SAVINGS);
        accounts.transfer(customer, checking.getAccountId(), savings.getAccountId(), new BigDecimal("50"));

        List<CustomerSummary> found = users.searchCustomers(employee, "car", null, null);
        assertEquals(List.of(new CustomerSummary(customer.personId(), "carl", "Carl Customer")), found);
        assertThrows(ValidationException.class, () -> users.searchCustomers(employee, " ", null, ""));

        assertEquals(List.of(checking.getAccountId(), savings.getAccountId()),
                users.getCustomerAccounts(employee, customer.personId()).stream().map(Account::getAccountId).toList());
        assertThrows(NotFoundException.class, () -> users.getCustomerAccounts(employee, 123456L));

        assertEquals(found, users.getAccountOwners(employee, savings.getAccountId()));
        assertThrows(NotFoundException.class, () -> users.getAccountOwners(employee, 123456L));

        assertEquals(2, accounts.getUserHistory(employee, customer.personId()).size());
        assertEquals(1, accounts.getUserHistory(employee, customer.personId(),
                TransactionFilter.builder().minAmount(new BigDecimal("100")).build()).size());
        assertEquals(2, accounts.searchHistory(employee, TransactionFilter.forAccount(checking.getAccountId())).size());
    }
}
