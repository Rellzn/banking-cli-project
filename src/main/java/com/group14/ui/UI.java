package com.group14.ui;

import java.io.Console;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.Scanner;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

import com.group14.config.ApplicationContext;
import com.group14.dao.banking.TransactionFilter;
import com.group14.exception.BankingException;
import com.group14.exception.InputClosedException;
import com.group14.model.Account;
import com.group14.model.Transaction;
import com.group14.model.enums.AccountStatus;
import com.group14.model.enums.AccountType;
import com.group14.model.enums.TransactionType;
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
import com.group14.service.UserDataService.Profile;
import static com.group14.service.Validators.MAX_NAME_LENGTH;
import static com.group14.service.Validators.MAX_PASSWORD_LENGTH;
import static com.group14.service.Validators.MIN_PASSWORD_LENGTH;


public class UI {
    private static final int PAGE_SIZE = 10;
    private static final int NOTE_MAX_LENGTH = 2000;
    private static final int LOG_FETCH_LIMIT = 500;
    private static final String FLAG_TAG = "SUSPICIOUS"; // a note carrying this tag is a suspicious flag
    private static final String FLAG_PREFIX = "Suspicious activity: ";
    //set to true for debugging, false for demonstration
    private static final boolean SHOW_ERROR_CAUSES = false;

    private final AccountService accounts;
    private final ActivityService activity;
    private final AuthService auth;
    private final UserDataService users;
    private Session session;
    private final Scanner in = new Scanner(System.in);
    
    private boolean warnedPasswordVisible = false;
    
    private record FlagView(List<Account> accounts, Map<Long, Integer> flags) {}
    
    
    public UI(ApplicationContext ctx) {
        this.accounts = ctx.accountService();
        this.activity = ctx.activityService();
        this.auth = ctx.authService();
        this.users = ctx.userDataService();
        this.session = Session.emptySession();
    };

    public void run() {
        while (true) {
            try {
                switch (session.role()) {
                    case USER -> { customerMenu(); }
                    case EMPLOYEE -> { employeeMenu(); }
                    case NONE -> {
                        if (!mainMenu()) {
                            System.out.println("\n Goodbye \n");
                            return;
                        }
                    }
                }
            } catch (InputClosedException e) {
                System.out.println("\n Input closed. Goodbye \n");
                return;
            } catch (BankingException | IllegalArgumentException | IllegalStateException e) {
                report(e);
            }
        }
    }

    //attempt an action, repeats the action until it succeeds without kicking out the user.
    private void attempt(Runnable action) {
        try {
            action.run();
        } catch (InputClosedException e) {
            throw e; // nothing more to read: let run() end the program
        } catch (BankingException | IllegalArgumentException | IllegalStateException e) {
            report(e);
        }
    }

    private void cancelled(String what) {
        System.out.println("Cancelling " + what);
    }

    private boolean confirm(String question) {
        System.out.println("\n " + question + " \n");
        return askMenu("[1] Confirm [0] Cancel > ", 1) == 1;
    }


    // ==========================================TOP LEVEL MENUS=================================================

    /** @return false to quit */
    private boolean mainMenu() {
        System.out.println("""
             ================================ WELCOME ================================
            ||                                                                       ||
            ||                          Revature Banking App                         ||
            ||                                                                       ||
             ========================================================================= \n
            """);
        switch(askMenu("\n[1] Register  [2] Customer login  [3] Employee login  [0] Quit > ", 3)) {
            case 1 -> register();
            case 2 -> customerLogin();
            case 3 -> employeeLogin();
            case 0 -> { return false; }
            default -> System.out.println("?");
        }
        return true;
    }

    private void register() {
        System.out.println("\n Registering New User \n");
        String first = askText("Please enter your First name: ", MAX_NAME_LENGTH);
        String last = askText("Please enter your Last name (blank for none): ", MAX_NAME_LENGTH);
        String userName = askText("Please enter a Username: ", MAX_NAME_LENGTH);
        String password = askPassword("Please enter a password: ");
        if (password.equals(askPassword("Please re-enter your password: "))) {
            if (confirm("Confirm new User Account?")) {
                System.out.println("Created new user " + auth.register(first, last, userName, password).getFullName());
            } else cancelled("new user registration");     
        } else {
            System.out.println("Given passwords don't match");
        }
    }

    private void customerLogin() {
        System.out.println("\n Customer Login \n");
        String userName = askText("Please enter your Username: ", MAX_NAME_LENGTH);
        String password = askPassword("Please enter your password: ");
        session = auth.login(userName, password);
        System.out.println("\n Welcome, " + session.fullName() + "! \n");
    }

    private void employeeLogin() {
        System.out.println("\n Employee Login \n");
        String userName = askText("Please enter your Username: ", MAX_NAME_LENGTH);
        String password = askPassword("Please enter your password: ");
        session = auth.loginEmployee(userName, password);
        System.out.println("\n Welcome, " + session.fullName() + "! \n");
    }

    private void logout() {
        System.out.println("\n Goodbye, " + session.fullName() + "! \n");
        session = Session.emptySession();
    }

    // ===========================================CUSTOMER MENUS====================================================

    private void customerMenu() {
        System.out.println("\n Logged in as " + session.fullName() + " (customer) \n");
        switch (askMenu("[1] My accounts  [2] Transaction history  [3] Profile and password  [0] Log out > ", 3)) {
            case 1 -> customerAccountMenu();
            case 2 -> customerHistoryMenu();
            case 3 -> profileMenu();
            case 0 -> logout();
            default -> System.out.println("?");
        }
    }
    // ========================================CUSTOMER: ACCOUNTS=================================================
    private void customerAccountMenu() {
        while (true) {
            attempt(() -> {
                System.out.println("\n My Accounts \n");
                listAccounts(accounts.getMyAccounts(session));
            });
            int choice = askMenu("""
                                 [1] View account details  [2] Open an account  [3] Deposit  
                                 [4] Withdraw  [5] Transfer  [6] Close an account  [0] Back > 
                                 """, 6);
            if (choice == 0) {
                return;
            }
            attempt(() -> customerAccountAction(choice));
        }
    }

    private void customerAccountAction(int choice) {
        switch (choice) {
            case 1 -> viewAccountDetails();
            case 2 -> openAccount();
            case 3 -> deposit();
            case 4 -> withdraw();
            case 5 -> transfer();
            case 6 -> closeAccount();
            default -> System.out.println("?");
        }
    }

    private void viewAccountDetails() {
        System.out.println("\n Account Details \n");
        Optional<Account> picked = pickOwnAccount("Which account would you like to view?");
        if (picked.isEmpty()) {
            return;
        }
        Account account = accounts.getAccount(session, picked.get().getAccountId());
        System.out.println();
        printAccountDetails(account);
        if (account.getStatus() == AccountStatus.FROZEN) {
            showFreezeReason(account.getAccountId());
        }
    }

    private void openAccount() {
        System.out.println("\n Opening New Account \n");
        int choice = askMenu("[1] Checking  [2] Savings  [0] Cancel > ", 2);
        if (choice == 0) {
            cancelled("account opening");
            return;
        }
        AccountType type = choice == 1 ? AccountType.CHECKING : AccountType.SAVINGS;
        if (confirm("Open a new " + type + " account?")) {
            Account created = accounts.openAccount(session, type);
            System.out.println("Opened " + type + " account #" + created.getAccountId());
        } else {
            cancelled("account opening");
        }
    }

    private void deposit() {
        System.out.println("\n Deposit \n");
        Optional<Account> account = pickOwnAccount("Which account would you like to deposit into");
        if (account.isEmpty()) {
            cancelled("deposit");
            return;
        }
        Optional<BigDecimal> amount = askAmount("Please enter the amount to deposit (blank to cancel): ");
        if (amount.isEmpty()) {
            cancelled("deposit");
            return;
        }
        long id = account.get().getAccountId();
        if (confirm("Deposit " + Parser.formatMoney(amount.get()) + " into account #" + id + "?")) {
            Account updated = accounts.deposit(session, id, amount.get());
            System.out.println("Deposit complete. New balance: " + Parser.formatMoney(updated.getBalance()));
        } else {
            cancelled("deposit");
        }
    }

    private void withdraw() {
        System.out.println("\n Withdrawal \n");
        Optional<Account> account = pickOwnAccount("Which account would you like to withdraw from");
        if (account.isEmpty()) {
            cancelled("withdrawal");
            return;
        }
        Optional<BigDecimal> amount = askAmount("Please enter the amount to withdraw (blank to cancel): ");
        if (amount.isEmpty()) {
            cancelled("withdrawal");
            return;
        }
        long id = account.get().getAccountId();
        if (confirm("Withdraw " + Parser.formatMoney(amount.get()) + " from account #" + id + "?")) {
            Account updated = accounts.withdraw(session, id, amount.get());
            System.out.println("Withdrawal complete. New balance: " + Parser.formatMoney(updated.getBalance()));
        } else {
            cancelled("withdrawal");
        }
    }

    private void transfer() {
        System.out.println("\n Transfer Funds \n");
        Optional<Account> source = pickOwnAccount("Which account would you like to transfer from");
        if (source.isEmpty()) {
            cancelled("transfer");
            return;
        }
        Optional<Long> destination = askDestination(source.get());
        if (destination.isEmpty()) {
            cancelled("transfer");
            return;
        }
        Optional<BigDecimal> amount = askAmount("Please enter the amount to transfer (blank to cancel): ");
        if (amount.isEmpty()) {
            cancelled("transfer");
            return;
        }
        long from = source.get().getAccountId();
        if (confirm("Transfer " + Parser.formatMoney(amount.get()) + " from account #" + from
                + " to account #" + destination.get() + "?")) {
            Account updated = accounts.transfer(session, from, destination.get(), amount.get());
            System.out.println("Transfer complete. New balance of account #" + from + ": "
                    + Parser.formatMoney(updated.getBalance()));
        } else {
            cancelled("transfer");
        }
    }

    private void closeAccount() {
        System.out.println("\n Closing Account \n An account can only be closed when it is empty. \n");
        Optional<Account> account = pickOwnAccount("Which account would you like to close");
        if (account.isEmpty()) {
            cancelled("account closure");
            return;
        }
        long id = account.get().getAccountId();
        if (confirm("Permanently close account #" + id + "? This cannot be undone.")) {
            Account closed = accounts.closeAccount(session, id);
            System.out.println("Account #" + id + " is now " + closed.getStatus());
        } else {
            cancelled("account closure");
        }
    }

    /** Where a transfer goes: one of the customer's other accounts, or any account number. */
    private Optional<Long> askDestination(Account source) {
        int choice = askMenu("\n[1] One of my other accounts  [2] Enter an account number  [0] Cancel > ", 2);
        if (choice == 1) {
            List<Account> others = accounts.getMyAccounts(session).stream()
                    .filter(a -> !a.getAccountId().equals(source.getAccountId()))
                    .toList();
            return pickAccount(others, "Which account would you like to transfer to?")
                    .map(Account::getAccountId);
        }
        if (choice == 2) {
            return askId("Please enter the destination account number (blank to cancel): ");
        }
        return Optional.empty();
    }

    /** The reason an employee gave for freezing this account. Returns reads the latest status note. */
    private void showFreezeReason(long accountId) {
        try {
            accountNote note = activity.getAccountStatusNote(session, accountId);
            System.out.println("Reason:   " + Parser.printable(note.getContent()));
        } catch (NoSuchElementException e) {
            System.out.println("Reason:   (no reason was recorded)");
        } catch (BankingException e) {
            System.out.println("Reason:   (unavailable right now)");
        }
    }


    // ==========================================CUSTOMER: HISTORY=================================================

    private void customerHistoryMenu() {
        while (true) {
            System.out.println("\n Transaction History \n");
            int choice = askMenu("[1] Recent transactions (all my accounts)  [2] One account  "
                    + "[3] With another account  [4] Search with filters  [0] Back > ", 4);
            if (choice == 0) {
                return;
            }
            attempt(() -> customerHistoryAction(choice));
        }
    }

    private void customerHistoryAction(int choice) {
        Set<Long> own = ownAccountIds();
        switch (choice) {
            case 1 -> showHistory(TransactionFilter.builder().build(), f -> accounts.getHistory(session, f), own);
            case 2 -> {
                Optional<Account> account = pickOwnAccount("Which account's history would you like to see");
                if (account.isPresent()) {
                    showHistory(TransactionFilter.forAccount(account.get().getAccountId()),
                            f -> accounts.getHistory(session, f), own);
                }
            }
            case 3 -> {
                Optional<Long> other = askId("Please enter the other account number (blank to cancel): ");
                if (other.isPresent()) {
                    showHistory(TransactionFilter.builder().counterpartyAccountId(other.get()).build(),
                            f -> accounts.getHistory(session, f), own);
                }
            }
            case 4 -> customerFilteredHistory(own);
            default -> {
            }
        }
    }

    private void customerFilteredHistory(Set<Long> own) {
        System.out.println("\n Search Transactions \n");
        TransactionFilter.Builder builder = TransactionFilter.builder();
        int scope = askMenu("[1] All my accounts  [2] One account  [0] Cancel > ", 2);
        if (scope == 0) {
            cancelled("search");
            return;
        }
        if (scope == 2) {
            Optional<Account> account = pickOwnAccount("Which account would you like to search");
            if (account.isEmpty()) {
                cancelled("search");
                return;
            }
            builder.accountId(account.get().getAccountId());
        }
        TransactionFilter filter = askFilterCriteria(builder, false);
        showHistory(filter, f -> accounts.getHistory(session, f), own);
    }

    // ======================================= CUSTOMER: PROFILE =================================================

    private void profileMenu() {
        while (true) {
            System.out.println("\n Profile \n");
            int choice = askMenu("[1] View profile  [2] Edit profile  [3] Change password  [0] Back > ", 3);
            if (choice == 0) {
                return;
            }
            attempt(() -> profileAction(choice));
        }
    }

    private void profileAction(int choice) {
        switch (choice) {
            case 1 -> viewProfile();
            case 2 -> editProfile();
            case 3 -> changePassword();
            default -> System.out.println("?");
        }
    }

    private void viewProfile() {
        Profile profile = users.getProfile(session);
        System.out.println("\n Your Profile \n");
        System.out.println("First name: " + Parser.printable(profile.firstName()));
        System.out.println("Last name:  " + (profile.lastName() == null ? "(none)" : Parser.printable(profile.lastName())));
        System.out.println("Username:   " + Parser.printable(profile.userName()));
    }

    private void editProfile() {
        System.out.println("\n Editing Profile \n Leave a field blank to keep its current value. \n");
        Profile current = users.getProfile(session);
        String first = askText("First name [" + Parser.printable(current.firstName()) + "]: ", MAX_NAME_LENGTH);
        String last = askText("Last name [" + (current.lastName() == null ? "none" : Parser.printable(current.lastName()))
                + "] (enter - to remove it): ", MAX_NAME_LENGTH);
        String userName = askText("Username [" + Parser.printable(current.userName()) + "]: ", MAX_NAME_LENGTH);

        String newFirst = first.isEmpty() ? current.firstName() : first;
        String newLast = last.isEmpty() ? current.lastName() : (last.equals("-") ? null : last);
        String newUserName = userName.isEmpty() ? current.userName() : userName;

        if (confirm("Save these changes to your profile?")) {
            session = users.updateProfile(session, newFirst, newLast, newUserName);
            System.out.println("Profile updated.");
        } else {
            cancelled("profile update");
        }
    }

    private void changePassword() {
        System.out.println("\n Changing Password \n");
        String current = askPassword("Please enter your current password: ");
        String next = askPassword("Please enter your new password: ");
        if (!next.equals(askPassword("Please re-enter your new password: "))) {
            System.out.println("Given passwords don't match");
            return;
        }
        if (confirm("Change your password?")) {
            users.changePassword(session, current, next);
            System.out.println("Password changed.");
        } else {
            cancelled("password change");
        }
    }

    // ============================================ EMPLOYEE MENUS ===============================================
    private void employeeMenu() {
        System.out.println("\n Logged in as " + session.fullName() + " (employee) \n");
        switch (askMenu("[1] Find customers  [2] Look up an account  [3] Wire funds  "
                + "[4] Search transactions  [5] My activity log  [0] Log out > ", 5)) {
            case 1 -> searchCustomers();
            case 2 -> lookupAccount();
            case 3 -> wire();
            case 4 -> employeeHistoryMenu();
            case 5 -> activityLogMenu();
            case 0 -> logout();
            default -> System.out.println("?");
        }
    }

    // ===================================== EMPLOYEE: CUSTOMERS AND ACCOUNTS ====================================
    private void searchCustomers() {
        System.out.println("\n Find Customers \n Leave a field blank to skip it. \n");
        String first = askText("First name contains: ", MAX_NAME_LENGTH);
        String last = askText("Last name contains: ", MAX_NAME_LENGTH);
        String userName = askText("Username contains: ", MAX_NAME_LENGTH);

        List<CustomerSummary> found = users.searchCustomers(session, first, last, userName);
        if (found.isEmpty()) {
            System.out.println("No customers matched that search.");
            return;
        }
        System.out.println();
        listCustomers(found);
        int choice = askPick(found.size(), "Which customer would you like to open");
        if (choice > 0) {
            customerDetailMenu(found.get(choice - 1));
        }
    }

    private void customerDetailMenu(CustomerSummary customer) {
        while (true) {
            FlagView view = accountsByFlags(users.getCustomerAccounts(session, customer.userId()));
            System.out.println("\n Customer: " + Parser.printable(customer.fullName()) + " ("
                    + Parser.printable(customer.userName()) + ", #" + customer.userId() + ") \n");
            listAccounts(view.accounts(), view.flags());
            int choice = askMenu("\n[1] Manage an account  [2] This customer's transaction history  [0] Back > ", 2);
            if (choice == 0) {
                return;
            }
            attempt(() -> {
                if (choice == 1) {
                    int n = askPick(view.accounts().size(), "Which account would you like to manage");
                    if (n > 0) {
                        employeeAccountMenu(view.accounts().get(n - 1).getAccountId());
                    }
                } else {
                    employeeUserHistory(customer.userId());
                }
            });
        }
    }

    private void lookupAccount() {
        System.out.println("\n Look Up Account \n");
        Optional<Long> id = askId("Please enter the account number (blank to cancel): ");
        if (id.isEmpty()) {
            cancelled("lookup");
            return;
        }
        employeeAccountMenu(id.get());
    }

    private void employeeAccountMenu(long accountId) {
        while (true) {
            Account account = accounts.lookupAccount(session, accountId);
            System.out.println("\n Account #" + accountId + " \n");
            attempt(() -> {
                printAccountDetails(account);
                printOwners(accountId);
                printFlagSummary(accountId);
            });
            int choice = askMenu("""
                [1] Transaction history  [2] Freeze  [3] Unfreeze  
                [4] Wire funds from this account  [5] Notes and flags  [0] Back > 
                """, 5);
            if (choice == 0) {
                return;
            }
            attempt(() -> employeeAccountAction(choice, accountId));
        }
    }

    private void employeeAccountAction(int choice, long accountId) {
        switch (choice) {
            case 1 -> showHistory(TransactionFilter.forAccount(accountId),
                    f -> accounts.searchHistory(session, f), Set.of(accountId));
            case 2 -> freezeAccount(accountId);
            case 3 -> unfreezeAccount(accountId);
            case 4 -> wire(accountId);
            case 5 -> employeeNotesMenu(accountId);
            default -> System.out.println("?");
        }
    }

    private void freezeAccount(long accountId) {
        System.out.println("\n Freeze Account #" + accountId + " \n The customer will be able to see the reason you give. \n");
        String reason = askText("Please enter the reason for freezing this account (blank to cancel): ", NOTE_MAX_LENGTH);
        if (reason.isEmpty()) {
            cancelled("freeze");
            return;
        }
        if (confirm("Freeze account #" + accountId + "?")) {
            Account frozen = accounts.freezeAccount(session, accountId, reason);
            System.out.println("Account #" + accountId + " is now " + frozen.getStatus());
        } else {
            cancelled("freeze");
        }
    }

    private void unfreezeAccount(long accountId) {
        System.out.println("\n Unfreeze Account #" + accountId + " \n");
        String reason = askText("Please enter the reason for unfreezing this account (blank to cancel): ", NOTE_MAX_LENGTH);
        if (reason.isEmpty()) {
            cancelled("unfreeze");
            return;
        }
        if (confirm("Unfreeze account #" + accountId + "?")) {
            Account unfrozen = accounts.unfreezeAccount(session, accountId, reason);
            System.out.println("Account #" + accountId + " is now " + unfrozen.getStatus());
        } else {
            cancelled("unfreeze");
        }
    }

    private void wire() {
        wire(null);
    }

    private void wire(Long fromAccount) {
        System.out.println("\n Wire Funds \n");
        Optional<Long> from = fromAccount != null
                ? Optional.of(fromAccount)
                : askId("Please enter the account number to send from (blank to cancel): ");
        if (from.isEmpty()) {
            cancelled("wire");
            return;
        }
        Optional<Long> to = askId("Please enter the account number to send to (blank to cancel): ");
        if (to.isEmpty()) {
            cancelled("wire");
            return;
        }
        Optional<BigDecimal> amount = askAmount("Please enter the amount to wire (blank to cancel): ");
        if (amount.isEmpty()) {
            cancelled("wire");
            return;
        }
        String message = askText("Please enter a note for this transfer (blank for none): ", NOTE_MAX_LENGTH);
        if (confirm("Wire " + Parser.formatMoney(amount.get()) + " from account #" + from.get()
                + " to account #" + to.get() + "?")) {
            Account updated = accounts.wire(session, from.get(), to.get(), amount.get(), message);
            System.out.println("Wire complete. New balance of account #" + from.get() + ": "
                    + Parser.formatMoney(updated.getBalance()));
        } else {
            cancelled("wire");
        }
    }

    // ==============================================EMPLOYEE: HISTORY===============================================

    private void employeeHistoryMenu() {
        while (true) {
            System.out.println("\n Search Transactions \n");
            int choice = askMenu("[1] For one account  [2] For one customer  [3] Across all accounts  [0] Back > ", 3);
            if (choice == 0) {
                return;
            }
            attempt(() -> employeeHistoryAction(choice));
        }
    }

    private void employeeHistoryAction(int choice) {
        switch (choice) {
            case 1 -> {
                    Optional<Long> id = askId("Please enter the account number (blank to cancel): ");
                    if (id.isEmpty()) {
                        cancelled("search");
                        return;
                    }       accounts.lookupAccount(session, id.get()); // a clear "not found" before any searching
                    TransactionFilter filter = askFilterCriteria(TransactionFilter.builder().accountId(id.get()), true);
                    showHistory(filter, f -> accounts.searchHistory(session, f), Set.of(id.get()));
                }
            case 2 -> {
                    Optional<Long> id = askId("Please enter the customer number (blank to cancel): ");
                    if (id.isEmpty()) {
                        cancelled("search");
                        return;
                    }       employeeUserHistory(id.get());
                }
            default -> {
                    TransactionFilter filter = askFilterCriteria(TransactionFilter.builder(), true);
                    showHistory(filter, f -> accounts.searchHistory(session, f), Set.of());
                }
        }
    }
    
    private void employeeUserHistory(long userId) {
        Set<Long> own = users.getCustomerAccounts(session, userId).stream()
                .map(Account::getAccountId)
                .collect(Collectors.toSet());
        int choice = askMenu("\n[1] Recent transactions  [2] Search with filters  [0] Cancel > ", 2);
        if (choice == 0) {
            cancelled("search");
            return;
        }
        TransactionFilter base = choice == 1
                ? TransactionFilter.builder().build()
                : askFilterCriteria(TransactionFilter.builder(), true);
        showHistory(base, f -> accounts.getUserHistory(session, userId, f), own);
    }



    // =========================================EMPLOYEE: NOTES AND FLAGS===============================================

    private void employeeNotesMenu(long accountId) {
        while (true) {
            System.out.println("\n Notes for Account #" + accountId + " \n Notes are only visible to employees. \n");
            int choice = askMenu("[1] View note history  [2] Filter notes  [3] Add a note  "
                    + "[4] Flag as suspicious  [0] Back > ", 4);
            if (choice == 0) {
                return;
            }
            attempt(() -> notesAction(choice, accountId));
        }
    }

    private void notesAction(int choice, long accountId) {
        switch (choice) {
            case 1 -> listNotes(activity.getNotes(session, accountId, LOG_FETCH_LIMIT));
            case 2 -> filterNotes(accountId);
            case 3 -> addNote(accountId);
            case 4 -> flagAccount(accountId);
            default -> System.out.println("?");
        }
    }

    private void filterNotes(long accountId) {
        int how = askMenu("\nFilter by:  [1] Category  [2] Tag  [3] Suspicious flags only  [0] Cancel > ", 3);
        if (how == 0) {
            return;
        }
        List<accountNote> all = activity.getNotes(session, accountId, LOG_FETCH_LIMIT);
        List<accountNote> matches;
        switch (how) {
            case 1 -> {
                Optional<noteCategory> category = pickNoteCategory();
                if (category.isEmpty()) {
                    return;
                }   matches = all.stream()
                        .filter(n -> String.valueOf(n.getCategory()).equals(category.get().name()))
                        .toList();
            }
            case 2 -> {
                String tag = askText("Please enter the tag (blank to cancel): ", Parser.MAX_TAG_LENGTH);
                if (tag.isEmpty()) {
                    return;
                }   matches = all.stream()
                        .filter(n -> n.getTags() != null && n.getTags().contains(tag))
                        .toList();
            }
            default -> matches = all.stream().filter(UI::isFlag).toList();
        }
        listNotes(matches);
    }

    private void addNote(long accountId) {
        System.out.println("\n Adding Note \n");
        Optional<noteCategory> category = pickNoteCategory();
        if (category.isEmpty()) {
            cancelled("note");
            return;
        }
        String content = askText("Please enter the note (blank to cancel): ", NOTE_MAX_LENGTH);
        if (content.isEmpty()) {
            cancelled("note");
            return;
        }
        List<String> tags = askTags("Please enter tags separated by commas (blank for none): ");
        if (confirm("Save this " + category.get() + " note on account #" + accountId + "?")) {
            activity.addNote(session, accountId, category.get(), content, tags);
            System.out.println("Note saved.");
        } else {
            cancelled("note");
        }
    }

    private void flagAccount(long accountId) {
        System.out.println("\n Flag Account #" + accountId + " as Suspicious \n");
        String reason = askText("Please enter why this account is suspicious (blank to cancel): ",
                NOTE_MAX_LENGTH - FLAG_PREFIX.length());
        if (reason.isEmpty()) {
            cancelled("flag");
            return;
        }
        if (confirm("Flag account #" + accountId + " as suspicious?")) {
            activity.addNote(session, accountId, noteCategory.GENERAL, FLAG_PREFIX + reason, List.of(FLAG_TAG));
            System.out.println("Account #" + accountId + " flagged.");
        } else {
            cancelled("flag");
        }
    }

    private Optional<noteCategory> pickNoteCategory() {
        noteCategory[] values = noteCategory.values();
        System.out.println();
        for (int i = 0; i < values.length; i++) {
            System.out.printf("%d. %s%n", i + 1, values[i]);
        }
        int choice = askPick(values.length, "Please choose a category");
        return choice == 0 ? Optional.empty() : Optional.of(values[choice - 1]);
    }

    private Optional<logCategory> pickLogCategory() {
        logCategory[] values = logCategory.values();
        System.out.println();
        for (int i = 0; i < values.length; i++) {
            System.out.printf("%d. %s%n", i + 1, values[i]);
        }
        int choice = askPick(values.length, "Please choose an action");
        return choice == 0 ? Optional.empty() : Optional.of(values[choice - 1]);
    }

    private void listNotes(List<accountNote> notes) {
        if (notes.isEmpty()) {
            System.out.println("(no notes)");
            return;
        }
        for (accountNote note : notes) {
            System.out.println("\n " + Parser.formatTime(note.getTimeCreated()) + "  " + note.getCategory()
                    + "  by employee #" + note.getEmployeeId() + (isFlag(note) ? "  [FLAGGED]" : ""));
            System.out.println("   " + Parser.printable(note.getContent()));
            if (note.getTags() != null && !note.getTags().isEmpty()) {
                System.out.println("   Tags: " + Parser.printable(String.join(", ", note.getTags())));
            }
        }
    }

    private static boolean isFlag(accountNote note) {
        return note.getTags() != null && note.getTags().contains(FLAG_TAG);
    }

    private static int countFlags(List<accountNote> notes) {
        return (int) notes.stream().filter(UI::isFlag).count();
    }

    private FlagView accountsByFlags(List<Account> list) {
        Map<Long, Integer> flags = new HashMap<>();
        boolean unavailable = false;
        for (Account account : list) {
            try {
                flags.put(account.getAccountId(),
                        countFlags(activity.getNotes(session, account.getAccountId(), LOG_FETCH_LIMIT)));
            } catch (BankingException e) {
                unavailable = true;
                flags.put(account.getAccountId(), 0);
            }
        }
        if (unavailable) {
            System.out.println("(Flags could not be loaded for some accounts.)");
        }
        List<Account> sorted = new ArrayList<>(list);
        sorted.sort(Comparator.comparingInt((Account a) -> flags.get(a.getAccountId())).reversed());
        return new FlagView(sorted, flags);
    }

    // ==============================================EMPLOYEE: ACTIVITY LOG=========================================

    private void activityLogMenu() {
        System.out.println("\n My Activity Log \n");
        List<activityLogEntry> all = activity.getMyActivity(session, LOG_FETCH_LIMIT);
        while (true) {
            int choice = askMenu("[1] Show recent  [2] Filter by action  [3] Filter by date range  [0] Back > ", 3);
            if (choice == 0) {
                return;
            }
            attempt(() -> activityAction(choice, all));
        }
    }

    private void activityAction(int choice, List<activityLogEntry> all) {
        List<activityLogEntry> shown;
        switch (choice) {
            case 1 -> shown = all;
            case 2 -> {
                Optional<logCategory> action = pickLogCategory();
                if (action.isEmpty()) {
                    return;
                }   shown = all.stream()
                        .filter(e -> String.valueOf(e.getLogCategory()).equals(action.get().name()))
                        .toList();
            }
            default -> {
                Optional<LocalDate> from = askDate("From date (YYYY-MM-DD, blank for any): ");
                Optional<LocalDate> to = askDate("To date, inclusive (YYYY-MM-DD, blank for any): ");
                if (from.isPresent() && to.isPresent() && from.get().isAfter(to.get())) {
                    System.out.println("The start date must not be after the end date.");
                    return;
                }   Instant start = from.map(Parser::startOfDayInstant).orElse(Instant.MIN);
                Instant end = to.map(d -> Parser.startOfDayInstant(d.plusDays(1))).orElse(Instant.MAX);
                shown = all.stream()
                        .filter(e -> e.getTimeCreated() != null
                                && !e.getTimeCreated().isBefore(start)
                                && e.getTimeCreated().isBefore(end))
                        .toList();
            }
        }
        System.out.println();
        listActivity(shown);
    }

    private void listActivity(List<activityLogEntry> entries) {
        if (entries.isEmpty()) {
            System.out.println("(no activity)");
            return;
        }
        int shown = Math.min(entries.size(), 50);
        System.out.printf("%-16s %-20s %s%n", "Time", "Action", "Employee");
        for (activityLogEntry entry : entries.subList(0, shown)) {
            System.out.printf("%-16s %-20s %s%n",
                    Parser.formatTime(entry.getTimeCreated()), entry.getLogCategory(), "#" + entry.getEmployeeId());
        }
        if (entries.size() > shown) {
            System.out.println("(showing the most recent " + shown + " of " + entries.size() + ")");
        }
    }

    // ==============================================LISTING HELPERS===============================================

    /** Version for customers, doesn't display flags */
    private void listAccounts(List<Account> list) {
        listAccounts(list, null);
    }
    
    /** List accounts with flags */
    private void listAccounts(List<Account> list, Map<Long, Integer> flagCounts) {
        if (list.isEmpty()) {
            System.out.println("(no accounts)");
            return;
        }
        boolean showFlags = flagCounts != null;
        System.out.printf("%-4s %-9s %-9s %-8s %14s%s%n",
                "No.", "Account", "Type", "Status", "Balance", showFlags ? "  Flags" : "");
        int number = 1;
        for (Account account : list) {
            String flags = "";
            if (showFlags) {
                int count = flagCounts.getOrDefault(account.getAccountId(), 0);
                flags = count > 0 ? "  FLAGGED x" + count : "";
            }
            System.out.printf("%-4s %-9s %-9s %-8s %14s%s%n",
                    number + ".", "#" + account.getAccountId(), account.getAccountType(),
                    account.getStatus(), Parser.formatMoney(account.getBalance()), flags);
            number++;
        }
    }
    
    private void listTransactions(List<Transaction> list, Set<Long> perspective) {
        if (list.isEmpty()) {
            System.out.println("(no transactions)");
            return;
        }
        System.out.printf("%-16s %-7s %-11s %14s  %-9s %-9s %s%n",
                "Date", "ID", "Type", "Amount", "Account", "Other", "Initiated by");
        for (Transaction t : list) {
            System.out.printf("%-16s %-7s %-11s %14s  %-9s %-9s %s%n",
                    Parser.formatTime(t.getCreatedAt()),
                    "#" + t.getTransactionId(),
                    t.getType(),
                    signedAmount(t, perspective),
                    "#" + t.getAccountId(),
                    t.getRelatedAccountId().map(id -> "#" + id).orElse("-"),
                    t.getInitiatedByEmployeeId().map(id -> "Employee #" + id).orElse("Customer"));
        }
    }

    private static String signedAmount(Transaction t, Set<Long> perspective) {
        String amount = Parser.formatMoney(t.getQuantity());
        if (perspective.isEmpty()) {
            return amount;
        }
        boolean fromMine = perspective.contains(t.getAccountId());
        boolean toMine = t.getRelatedAccountId().map(perspective::contains).orElse(false);
        return switch (t.getType()) {
            case DEPOSIT -> "+" + amount;
            case WITHDRAWAL, SERVICES -> "-" + amount;
            case TRANSFER -> fromMine && toMine ? amount : (fromMine ? "-" + amount : "+" + amount);
        };
    }

    private void listCustomers(List<CustomerSummary> list) {
        System.out.printf("%-4s %-9s %-20s %s%n", "No.", "Customer", "Username", "Name");
        int number = 1;
        for (CustomerSummary c : list) {
            System.out.printf("%-4s %-9s %-20s %s%n",
                    number + ".", "#" + c.userId(), Parser.printable(c.userName()), Parser.printable(c.fullName()));
            number++;
        }
    }

    private void printAccountDetails(Account account) {
        System.out.println("Account:  #" + account.getAccountId());
        System.out.println("Type:     " + account.getAccountType());
        System.out.println("Status:   " + account.getStatus());
        System.out.println("Balance:  " + Parser.formatMoney(account.getBalance()));
        System.out.println("Opened:   " + Parser.formatTime(account.getCreatedAt()));
    }

    private void printOwners(long accountId) {
        List<CustomerSummary> owners = users.getAccountOwners(session, accountId);
        String names = owners.isEmpty()
                ? "(none)"
                : owners.stream()
                        .map(o -> Parser.printable(o.fullName()) + " (" + Parser.printable(o.userName()) + ", #" + o.userId() + ")")
                        .collect(Collectors.joining(", "));
        System.out.println("Owners:   " + names);
    }

    private void printFlagSummary(long accountId) {
        int count = countFlags(activity.getNotes(session, accountId, LOG_FETCH_LIMIT));
        System.out.println("Flags:    " + (count == 0 ? "none" : count + " suspicious flag(s)"));
    }

    
    // ==============================================HISTORY PAGING/FILTERS===============================================
    /** Asks for the optional search criteria and adds them to the builder. Blank answers skip a criterion. */
    private TransactionFilter askFilterCriteria(TransactionFilter.Builder builder, boolean forEmployee) {
        System.out.println("\n Leave a criterion blank to skip it \n");
        switch (askMenu("Type:  [1] Deposits  [2] Withdrawals  [3] Transfers  [4] Service fees  [0] Any type > ", 4)) {
            case 1 -> builder.types(TransactionType.DEPOSIT);
            case 2 -> builder.types(TransactionType.WITHDRAWAL);
            case 3 -> builder.types(TransactionType.TRANSFER);
            case 4 -> builder.types(TransactionType.SERVICES);
            default -> { }
        }
        askDate("From date (YYYY-MM-DD, blank for any): ")
                .ifPresent(d -> builder.from(Parser.startOfDay(d)));
        askDate("To date, inclusive (YYYY-MM-DD, blank for any): ")
                .ifPresent(d -> builder.to(Parser.startOfDay(d.plusDays(1))));
        askAmount("Minimum amount (blank for any): ").ifPresent(builder::minAmount);
        askAmount("Maximum amount (blank for any): ").ifPresent(builder::maxAmount);
        askId("Only transactions with this other account number (blank for any): ")
                .ifPresent(builder::counterpartyAccountId);
        if (forEmployee) {
            switch (askMenu("Initiated by:  [1] Employees only (wires and fees)  [2] Customers only  [0] Anyone > ", 2)) {
                case 1 -> builder.employeeInitiated(true);
                case 2 -> builder.employeeInitiated(false);
                default -> { }
            }
        }
        return builder.build();
    }

    private void showHistory(TransactionFilter base, Function<TransactionFilter, List<Transaction>> fetch,
                             Set<Long> perspective) {
        int offset = 0;
        while (true) {
            TransactionFilter page = base.toBuilder().limit(PAGE_SIZE).offset(offset).build();
            List<Transaction> rows = fetch.apply(page);
            if (rows.isEmpty() && offset > 0) {
                System.out.println("\nThere are no more transactions.");
                offset -= PAGE_SIZE;
                continue;
            }
            System.out.println("\n Transactions (page " + (offset / PAGE_SIZE + 1) + ") \n");
            listTransactions(rows, perspective);

            boolean hasMore = rows.size() == PAGE_SIZE;
            if (!hasMore && offset == 0) {
                return; // everything fit on one page
            }
            switch (askMenu("\n[1] Next page  [2] Previous page  [0] Back > ", 2)) {
                case 1 -> {
                    if (hasMore) {
                        offset += PAGE_SIZE;
                    } else {
                        System.out.println("That was the last page.");
                    }
                }
                case 2 -> {
                    if (offset > 0) {
                        offset -= PAGE_SIZE;
                    } else {
                        System.out.println("You are on the first page.");
                    }
                }
                default -> {
                    return;
                }
            }
        }
    }

    // ==================================================MENU UTILITIES===============================================

    private int askPick(int count, String prompt) {
        if (count == 0) {
            System.out.println("There is nothing to choose from.");
            return 0;
        }
        return askMenu("\n" + prompt + " (0 to cancel) > ", count);
    }

    private Optional<Account> pickAccount(List<Account> choices, String prompt) {
        if (choices.isEmpty()) {
            System.out.println("There are no accounts to choose from.");
            return Optional.empty();
        }
        listAccounts(choices);
        int choice = askPick(choices.size(), prompt);
        return choice == 0 ? Optional.empty() : Optional.of(choices.get(choice - 1));
    }

    private Optional<Account> pickOwnAccount(String prompt) {
        return pickAccount(accounts.getMyAccounts(session), prompt);
    }

    private Set<Long> ownAccountIds() {
        return accounts.getMyAccounts(session).stream()
                .map(Account::getAccountId)
                .collect(Collectors.toSet());
    }

    //================================================INPUT=====================================================

    private Optional<Long> askId(String prompt) {
        while (true) {
            String entry = Parser.readLine(prompt, in).strip();
            if (entry.isEmpty()) {
                return Optional.empty();
            }
            Optional<Long> id = Parser.parseId(entry);
            if (id.isPresent()) {
                return id;
            }
            System.out.println("Please enter a number (digits only), or leave it blank.");
        }
    }

    private int askMenu(String prompt, int optCount) {
        if (optCount < 1) {
            throw new IllegalArgumentException("optCount must be at least 1"); // bugCatcher
        }
        while (true) {
            String entry = Parser.readLine(prompt, in).strip();
            if (Parser.OPTION_FORMAT.matcher(entry).matches()) {
                int choice = Integer.parseInt(entry);
                if (choice >= 0 && choice <= optCount) {
                    return choice;
                }
            }
            System.out.println("Please enter a number from 0 to " + optCount + ".");
        }
    }

    private String askText(String prompt, int maxLength) {
        if (maxLength < 1) {
            throw new IllegalArgumentException("maxLength must be at least 1"); // bugCatcher
        }
        while (true) {
            String entry = Parser.readLine(prompt, in).strip();
            if (entry.length() > maxLength) {
                System.out.println("Please keep that to " + maxLength + " characters or fewer.");
            } else if (entry.codePoints().anyMatch(Character::isISOControl)) {
                System.out.println("Please use plain text only (no control characters).");
            } else {
                return entry;
            }
        }
    }

    private Optional<BigDecimal> askAmount(String prompt) {
        while (true) {
            String entry = Parser.readLine(prompt, in).strip();
            if (entry.isEmpty()) {
                return Optional.empty();
            }
            if (!Parser.AMOUNT_FORMAT.matcher(entry).matches()) {
                System.out.println("Please enter a plain number such as 50 or 125.50 (up to 4 decimal places).");
                continue;
            }
            BigDecimal amount = new BigDecimal(entry); // should be safe from pattern matcher
            if (amount.signum() <= 0) {
                System.out.println("The amount must be greater than 0.");
                continue;
            }
            return Optional.of(amount);
        }
    }

    private List<String> askTags(String prompt) {
        while (true) {
            String entry = askText(prompt, 200);
            try {
                return Parser.parseTags(entry);
            } catch (IllegalArgumentException e) {
                System.out.println(e.getMessage());
            }
        }
    }

    /** A calendar date. Blank returns empty so the user can skip. */
    private Optional<LocalDate> askDate(String prompt) {
        while (true) {
            String entry = Parser.readLine(prompt, in).strip();
            if (entry.isEmpty()) {
                return Optional.empty();
            }
            Optional<LocalDate> date = Parser.parseDate(entry);
            if (date.isPresent()) {
                return date;
            }
            System.out.println("Please enter a real date as YYYY-MM-DD (for example 2026-12-31), or leave it blank.");
        }
    }

    private String askPassword(String prompt) {
        Console console = System.console();
        boolean canHide = consoleCanHideInput(console);

        while (true) {
            String password;
            if (canHide) {
                char[] typed = console.readPassword("%s", prompt);
                if (typed == null) {
                    throw new InputClosedException();
                }
                password = new String(typed);
                Arrays.fill(typed, ' '); // don't leave the characters sitting in the array
            } else {
                if (!warnedPasswordVisible) {
                    System.out.println("Note: this terminal cannot hide typing, so your password will be visible.");
                    warnedPasswordVisible = true;
                }
                password = Parser.readLine(prompt, in);
            }

            if (password.length() < MIN_PASSWORD_LENGTH || password.length() > MAX_PASSWORD_LENGTH) {
                System.out.printf("Passwords must be between %d and %d characters.\n", MIN_PASSWORD_LENGTH, MAX_PASSWORD_LENGTH);
                continue;
            }
            return password;
        }
    }

    private static boolean consoleCanHideInput(Console console) {
        if (console == null) {
            return false;
        }
        try {
            return Boolean.TRUE.equals(Console.class.getMethod("isTerminal").invoke(console));
        } catch (ReflectiveOperationException e) {
            return true;
        }
    }

    private void report(RuntimeException e) {
        System.out.println("Error: " + Parser.printable(e.getMessage()));
        if (SHOW_ERROR_CAUSES && e.getCause() != null) {
            System.out.println("  Cause: " + Parser.printable(e.getCause().getMessage()));
        }
    }

}
