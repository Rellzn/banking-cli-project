package com.group14.service;

import java.util.List;

import org.mindrot.jbcrypt.BCrypt;

import com.group14.dao.banking.AccountDao;
import com.group14.dao.banking.UserDao;
import com.group14.exception.AuthenticationException;
import com.group14.exception.NotFoundException;
import com.group14.exception.ValidationException;
import com.group14.model.Account;
import com.group14.model.User;
import static com.group14.service.Validators.isBlank;
import static com.group14.service.Validators.optionalText;
import static com.group14.service.Validators.passwordMatches;
import static com.group14.service.Validators.requirePassword;
import static com.group14.service.Validators.requireText;

public class UserDataService {
    private static final int SEARCH_LIMIT = 20;

    public record CustomerSummary(long userId, String userName, String fullName) {
        static CustomerSummary of(User user) {
            return new CustomerSummary(user.getUserId(), user.getUserName(), user.getFullName());
        }
    }

    public record Profile(String firstName, String lastName, String userName) {}

    private final UserDao users;
    private final AccountDao accounts;

    public UserDataService(UserDao users, AccountDao accounts) {
        this.users = users;
        this.accounts = accounts;
    }

    public Profile getProfile(Session session) {
        Session.requireCustomer(session);
        User user = loadUser(session);
        return new Profile(user.getFirstName(), user.getLastName(), user.getUserName());
    }

    public Session updateProfile(Session session, String firstName, String lastName, String userName) {
        Session.requireCustomer(session);
        String first = requireText(firstName, "First name");
        String last = optionalText(lastName, "Last name");
        String name = requireText(userName, "Username");

        if (!users.updateProfile(session.personId(), first, last, name)) {
            throw NotFoundException.of("User", session.personId());
        }
        return Session.of(loadUser(session));
    }

    public void changePassword(Session session, String currentPassword, String newPassword) {
        Session.requireCustomer(session);
        User user = loadUser(session);

        if (!passwordMatches(currentPassword, user.getPasswordHash())) {
            throw new AuthenticationException("Current password is incorrect");
        }
        requirePassword(newPassword);
        if (passwordMatches(newPassword, user.getPasswordHash())) {
            throw new ValidationException("New password must be different from the current password");
        }
        users.updatePasswordHash(session.personId(), BCrypt.hashpw(newPassword, BCrypt.gensalt()));
    }

    public List<CustomerSummary> searchCustomers(Session session, String firstName, String lastName,
                                                 String userName) {
        Session.requireEmployee(session);
        if (isBlank(firstName) && isBlank(lastName) && isBlank(userName)) {
            throw new ValidationException("Please enter at least one search term");
        }
        return users.search(firstName, lastName, userName, SEARCH_LIMIT).stream()
                .map(CustomerSummary::of)
                .toList();
    }

    public List<Account> getCustomerAccounts(Session session, long customerUserId) {
        Session.requireEmployee(session);
        users.findById(customerUserId)
                .orElseThrow(() -> NotFoundException.of("Customer", customerUserId));
        return accounts.findByUserId(customerUserId);
    }

    public List<CustomerSummary> getAccountOwners(Session session, long accountId) {
        Session.requireEmployee(session);
        accounts.findById(accountId)
                .orElseThrow(() -> NotFoundException.of("Account", accountId));
        return users.findByAccountId(accountId).stream()
                .map(CustomerSummary::of)
                .toList();
    }

    private User loadUser(Session session) {
        return users.findById(session.personId())
                .orElseThrow(() -> NotFoundException.of("User", session.personId()));
    }

    
}
