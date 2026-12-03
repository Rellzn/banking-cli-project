package com.group14.integration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.PrintStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Duration;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import com.group14.config.ApplicationContext;
import com.group14.integration.support.Integration;
import com.group14.integration.support.IntegrationEnvironment;
import com.group14.integration.support.RequiresMongo;
import com.group14.model.Account;
import com.group14.model.enums.AccountStatus;
import com.group14.model.enums.AccountType;
import com.group14.service.Session;
import com.group14.ui.UI;

/**
 * Drives the real command-line UI with scripted keyboard input, on top of the real services
 * and databases, and checks both what the user is shown and what ends up stored.
 *
 * The UI takes its services from an ApplicationContext, whose constructor connects to the
 * real databases; a mock context hands it the services of the test environment instead.
 */
@Integration
class UiEndToEndIntegrationTest {

    private static final String PASSWORD = "ui-password-1";

    private final IntegrationEnvironment env;
    private final InputStream originalIn = System.in;
    private final PrintStream originalOut = System.out;

    UiEndToEndIntegrationTest(IntegrationEnvironment env) {
        this.env = env;
    }

    @AfterEach
    void restoreConsole() {
        System.setIn(originalIn);
        System.setOut(originalOut);
    }

    /** Runs the UI until it quits or the input runs out, returning everything it printed. */
    private String runUi(String... lines) {
        ApplicationContext ctx = mock(ApplicationContext.class);
        when(ctx.accountService()).thenReturn(env.accountService());
        when(ctx.activityService()).thenReturn(env.activityService());
        when(ctx.authService()).thenReturn(env.authService());
        when(ctx.userDataService()).thenReturn(env.userDataService());

        String script = String.join(System.lineSeparator(), lines) + System.lineSeparator();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        System.setIn(new ByteArrayInputStream(script.getBytes(StandardCharsets.UTF_8)));
        System.setOut(new PrintStream(out, true, StandardCharsets.UTF_8));
        try {
            UI ui = new UI(ctx); // reads System.in from construction
            assertTimeoutPreemptively(Duration.ofSeconds(60), ui::run, "UI did not finish; is it waiting for input?");
        } finally {
            System.setOut(originalOut);
        }
        return out.toString(StandardCharsets.UTF_8);
    }

    private Session seedCustomer(String userName) {
        env.authService().register("Seed", "Customer", userName, PASSWORD);
        return env.authService().login(userName, PASSWORD);
    }

    private static void assertShown(String output, String expected) {
        assertTrue(output.contains(expected), () -> "Expected the UI to print \"" + expected + "\" but it printed:\n" + output);
    }

    private static void assertAmount(String expected, BigDecimal actual) {
        assertEquals(0, new BigDecimal(expected).compareTo(actual), "expected " + expected + " but was " + actual);
    }

    // ===================================================================== customer journeys

    @Test
    void newCustomerRegistersOpensAnAccountAndMovesMoney() {
        String output = runUi(
                "1",                              // main: register
                "Uma", "User", "uma", PASSWORD, PASSWORD,
                "1",                              // confirm
                "2",                              // main: customer login
                "uma", PASSWORD,
                "1",                              // customer: my accounts
                "2", "1", "1",                    // open account: checking, confirm
                "3", "1", "100", "1",             // deposit into account 1: 100, confirm
                "4", "1", "30.5", "1",            // withdraw from account 1: 30.5, confirm
                "0",                              // back
                "0",                              // log out
                "0");                             // quit

        assertShown(output, "Created new user Uma User");
        assertShown(output, "Welcome, Uma User!");
        assertShown(output, "Opened CHECKING account #");
        assertShown(output, "Deposit complete. New balance: 100.00");
        assertShown(output, "Withdrawal complete. New balance: 69.50");
        assertShown(output, "Goodbye");

        Session uma = env.authService().login("uma", PASSWORD);
        Account account = env.accountService().getMyAccounts(uma).get(0);
        assertEquals(AccountType.CHECKING, account.getAccountType());
        assertAmount("69.50", account.getBalance());
        assertEquals(2, env.accountService().getHistory(uma, account.getAccountId()).size());
    }

    @Test
    void customerTransfersToAnotherCustomerByAccountNumberAndSeesItInHistory() {
        Session sender = seedCustomer("sender");
        Account from = env.accountService().openAccount(sender, AccountType.CHECKING);
        env.accountService().deposit(sender, from.getAccountId(), new BigDecimal("80"));
        Session receiver = seedCustomer("receiver");
        Account to = env.accountService().openAccount(receiver, AccountType.SAVINGS);

        String output = runUi(
                "2", "sender", PASSWORD,          // customer login
                "1",                              // my accounts
                "5", "1",                         // transfer from account 1
                "2", String.valueOf(to.getAccountId()), // destination by number
                "25", "1",                        // amount, confirm
                "0",                              // back
                "2", "1",                         // history: recent transactions
                "0",                              // back
                "0", "0");                        // log out, quit

        assertShown(output, "Transfer complete. New balance of account #" + from.getAccountId() + ": 55.00");
        assertShown(output, "-25.00");
        assertShown(output, "+80.00");
        assertAmount("25", env.accountService().getAccount(receiver, to.getAccountId()).getBalance());
    }

    @Test
    void mistakesAreReportedAndTheSessionCarriesOn() {
        Session me = seedCustomer("oops");
        Account a = env.accountService().openAccount(me, AccountType.CHECKING);
        env.accountService().deposit(me, a.getAccountId(), new BigDecimal("10"));

        String output = runUi(
                "2", "oops", "wrong-password",    // failed login
                "9",                              // out-of-range menu choice
                "2", "oops", PASSWORD,            // login
                "1",                              // my accounts
                "4", "1", "abc", "50", "1",       // withdraw: bad amount, then too much, confirm
                "6", "1", "1",                    // close a non-empty account, confirm
                "0", "0", "0");

        assertShown(output, "Error: Invalid username or password");
        assertShown(output, "Please enter a number from 0 to 3.");
        assertShown(output, "Please enter a plain number");
        assertShown(output, "Error: Insufficient funds");
        assertShown(output, "must be empty to close");
        assertShown(output, "Goodbye");

        Account after = env.accountService().getAccount(me, a.getAccountId());
        assertAmount("10", after.getBalance());
        assertEquals(AccountStatus.ACTIVE, after.getStatus());
    }

    @Test
    void cancellingAConfirmationChangesNothing() {
        Session me = seedCustomer("hesitant");
        Account a = env.accountService().openAccount(me, AccountType.CHECKING);

        String output = runUi(
                "2", "hesitant", PASSWORD,
                "1",
                "3", "1", "40", "0",              // deposit, then cancel at the confirmation
                "0", "0", "0");

        assertShown(output, "Cancelling deposit");
        assertAmount("0", env.accountService().getAccount(me, a.getAccountId()).getBalance());
        assertTrue(env.accountService().getHistory(me, a.getAccountId()).isEmpty());
    }

    @Test
    void endOfInputExitsCleanly() {
        String output = runUi("2", "someone");   // input ends while asking for the password

        assertShown(output, "Input closed. Goodbye");
    }

    @Test
    void profileEditAndPasswordChangeThroughTheMenus() {
        seedCustomer("editme");

        String output = runUi(
                "2", "editme", PASSWORD,
                "3",                              // profile and password
                "2", "Edited", "-", "edited", "1",// first name, remove last name, new user name, confirm
                "3", PASSWORD, "new-password-9", "new-password-9", "1",
                "1",                              // view profile
                "0", "0", "0");

        assertShown(output, "Profile updated.");
        assertShown(output, "Password changed.");
        assertShown(output, "Last name:  (none)");
        assertShown(output, "Username:   edited");
        assertEquals("Edited", env.authService().login("edited", "new-password-9").fullName());
    }

    // ===================================================================== employee journeys

    @Test
    @RequiresMongo
    void employeeFreezesAnAccountAndTheCustomerSeesWhy() {
        env.createEmployee("Ivy", "Investigator", "ivy");
        Session me = seedCustomer("suspect");
        Account a = env.accountService().openAccount(me, AccountType.CHECKING);
        env.accountService().deposit(me, a.getAccountId(), new BigDecimal("300"));

        String output = runUi(
                "3", "ivy", IntegrationEnvironment.EMPLOYEE_PASSWORD, // employee login
                "2", String.valueOf(a.getAccountId()),               // look up the account
                "2", "Unusual overseas activity", "1",                // freeze with reason, confirm
                "5", "4", "Matches known fraud pattern", "1",         // notes: flag as suspicious
                "0",                                                  // back from notes
                "0",                                                  // back from the account
                "0",                                                  // employee log out
                "2", "suspect", PASSWORD,                             // customer login
                "1", "1", "1",                                        // my accounts, view details of #1
                "3", "1", "5", "1",                                   // try to deposit 5
                "0", "0", "0");

        assertShown(output, "Owners:   Seed Customer (suspect, #" + me.personId() + ")");
        assertShown(output, "Account #" + a.getAccountId() + " is now FROZEN");
        assertShown(output, "Account #" + a.getAccountId() + " flagged.");
        assertShown(output, "Flags:    1 suspicious flag(s)");
        assertShown(output, "Status:   FROZEN");
        assertShown(output, "Reason:   Unusual overseas activity");
        assertShown(output, "Error: Operation not allowed on non-active account");

        assertEquals(AccountStatus.FROZEN, env.accountService().getAccount(me, a.getAccountId()).getStatus());
        assertEquals(2, env.noteDao().countByAccountId(a.getAccountId()), "freeze reason + suspicious flag");
    }

    @Test
    @RequiresMongo
    void employeeWiresFundsAndFindsTheCustomer() {
        env.createEmployee("Walt", null, "walt");
        Session payer = seedCustomer("payer");
        Account from = env.accountService().openAccount(payer, AccountType.CHECKING);
        env.accountService().deposit(payer, from.getAccountId(), new BigDecimal("1000"));
        Session payee = seedCustomer("payee");
        Account to = env.accountService().openAccount(payee, AccountType.CHECKING);

        String output = runUi(
                "3", "walt", IntegrationEnvironment.EMPLOYEE_PASSWORD,
                "3", String.valueOf(from.getAccountId()), String.valueOf(to.getAccountId()),
                "250", "Settlement", "1",                             // wire, note, confirm
                "1", "", "", "payee",                                 // find customers by user name
                "1",                                                  // open the only match
                "2", "1",                                             // their history: recent
                "0",                                                  // back from customer
                "5", "1", "0",                                        // my activity log: show recent, back
                "0", "0");

        assertShown(output, "Wire complete. New balance of account #" + from.getAccountId() + ": 750.00");
        assertShown(output, "Customer: Seed Customer (payee, #" + payee.personId() + ")");
        assertShown(output, "Employee #");
        assertShown(output, "WIRE_TRANSFER");
        assertFalse(output.contains("Error:"), output);

        assertAmount("250", env.accountService().getAccount(payee, to.getAccountId()).getBalance());
    }
}
