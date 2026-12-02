package com.group14.service;

import java.math.BigDecimal;
import java.util.List;

import com.group14.dao.banking.AccountDao;
import com.group14.dao.banking.TransactionDao;
import com.group14.dao.banking.TransactionFilter;
import com.group14.dao.banking.TransactionRunner;
import com.group14.exception.DataAccessException;
import com.group14.exception.NotFoundException;
import com.group14.exception.UnauthorizedException;
import com.group14.exception.ValidationException;
import com.group14.model.Account;
import com.group14.model.Transaction;
import com.group14.model.enums.AccountStatus;
import com.group14.model.enums.AccountType;
import com.group14.model.mongo.logCategory;
import com.group14.model.mongo.noteCategory;

public class AccountService {
    private static final int MAX_DECIMAL_PLACES = 4;
    private final AccountDao accounts;
    private final TransactionDao transactions;
    private final TransactionRunner tx;
    private final ActivityService activity;

    public AccountService(AccountDao accounts, TransactionDao transactions, TransactionRunner tx, ActivityService activity) {
        this.accounts = accounts;
        this.transactions = transactions;
        this.tx = tx;
        this.activity = activity;
    }

    public Account openAccount(Session session, AccountType type) {
        Session.requireCustomer(session);
        if (type == null) {
            throw new ValidationException("Please choose an account type");
        }
        return tx.call(() -> {
            Account created = accounts.insert(
                    new Account(null, BigDecimal.ZERO, type, AccountStatus.ACTIVE, null, null));
            accounts.linkUserToAccount(session.personId(), created.getAccountId());
            return created;
        });
    }

    public Account closeAccount(Session session, long accountId) {
        Session.requireCustomer(session);
        requireOwner(session, accountId);

        return tx.call(() -> {
            requireOwner(session, accountId);
            Account account = lockAccount(accountId);
            account.close();
            saveAccount(account);
            return account;
        });
    } 

    public List<Account> getMyAccounts(Session session) {
        Session.requireCustomer(session);
        return accounts.findByUserId(session.personId());
    }

    public Account getAccount(Session session, long accountId) {
        Session.requireCustomer(session);
        requireOwner(session, accountId);
        return accounts.findById(accountId)
                .orElseThrow(() -> NotFoundException.of("Account", accountId));
    }

    public Account deposit(Session session, long accountId, BigDecimal amount) {
        Session.requireCustomer(session);
        requireAmount(amount);
        return tx.call(() -> {
            requireOwner(session, accountId);
            Account account = lockAccount(accountId);
            account.deposit(amount);
            saveAccount(account);
            transactions.insert(Transaction.deposit(accountId, amount));
            return account;
        });
    }

    public Account withdraw(Session session, long accountId, BigDecimal amount) {
        Session.requireCustomer(session);
        requireAmount(amount);
        return tx.call(() -> {
            requireOwner(session, accountId);
            Account account = lockAccount(accountId);
            account.withdraw(amount);
            saveAccount(account);
            transactions.insert(Transaction.withdrawal(accountId, amount));
            return account;
        });
    }

    public Account transfer(Session session, long fromAccountId, long toAccountId, BigDecimal amount) {
        Session.requireCustomer(session);
        requireAmount(amount);
        if (fromAccountId == toAccountId) {
            throw new ValidationException("Cannot transfer to the same account");
        }
        requireOwner(session, fromAccountId);
        requireDifferent(fromAccountId, toAccountId);
        Transaction entry = Transaction.transfer(fromAccountId, toAccountId, amount);
        return tx.call(() -> moveFunds(fromAccountId, toAccountId, amount, entry));
    }

   

    // Customers own transactions 
    public List<Transaction> getHistory(Session session, long accountId) {
        return getHistory(session, TransactionFilter.forAccount(accountId));
    }


    // Filtered transaction history for a customer. Limited to transactions they participated in 
    public List<Transaction> getHistory(Session session, TransactionFilter filter) {
        Session.requireCustomer(session);
        filter.getUserId().ifPresent(id -> {
            if (id != session.personId()) {
                throw new UnauthorizedException("You can only view your own transactions");
            }
        });

        TransactionFilter scoped;
        if (filter.getAccountId().isPresent()) {
            requireOwner(session, filter.getAccountId().get());
            scoped = filter;
        } else {
            scoped = filter.toBuilder().userId(session.personId()).build();
        }

        return transactions.find(scoped);
    }

    // Customer transactions involving another account 
    public List<Transaction> getHistoryWithAccount(Session session, long counterpartyAccountId) {
        return getHistory(session,
                TransactionFilter.builder().counterpartyAccountId(counterpartyAccountId).build());
    }
    
    private void requireOwner(Session session, long accountId) {
        if (!accounts.isOwner(session.personId(), accountId)) {
            throw NotFoundException.of("Account", accountId);
        }
    }


    // Employee actions

        public Account freezeAccount(Session session, long accountId, String reason) {
        Session.requireEmployee(session);
        String why = requireReason(reason, "freezing");

        Account frozen = tx.call(() -> {
            Account account = lockAccount(accountId);
            account.freeze();
            saveAccount(account);
            return account;
        });

        // Only reached if the transaction committed, so we never log a freeze that didn't happen.
        activity.recordAction(session, accountId, logCategory.FROZEN, noteCategory.ACCOUNT_STATUS, why);
        return frozen;
    }

    public Account unfreezeAccount(Session session, long accountId, String reason) {
        Session.requireEmployee(session);
        String why = requireReason(reason, "unfreezing");
        Account unfrozen = tx.call(() -> {
            Account account = lockAccount(accountId);
            account.unfreeze();
            saveAccount(account);
            return account;
        });
        activity.recordAction(session, accountId, logCategory.UNFROZEN, noteCategory.ACCOUNT_STATUS, why);
        return unfrozen;
    }

    public Account wire(Session session, long fromAccountId, long toAccountId,
                        BigDecimal amount, String message) {
        Session.requireEmployee(session);
        requireAmount(amount);
        requireDifferent(fromAccountId, toAccountId);
        if (message != null && !message.isBlank()) {
            ActivityService.requireNoteText(message); // check length before any money moves
        }
        Transaction entry = Transaction.wire(fromAccountId, toAccountId, amount, session.personId());

        Account from = tx.call(() -> moveFunds(fromAccountId, toAccountId, amount, entry));

        activity.recordAction(session, fromAccountId, logCategory.WIRE_TRANSFER, noteCategory.GENERAL, message);
        return from;
    }

    public Account lookupAccount(Session session, long accountId) {
        Session.requireEmployee(session);
        return accounts.findById(accountId)
                .orElseThrow(() -> NotFoundException.of("Account", accountId));
    }

    // Unrestricted transaction search 
    public List<Transaction> searchHistory(Session session, TransactionFilter filter) {
        Session.requireEmployee(session);
        return transactions.find(filter);
    }

    // Everything one customer took part in, across all their accounts 
    public List<Transaction> getUserHistory(Session session, long userId) {
        return getUserHistory(session, userId, TransactionFilter.builder().build());
    }

    // One customer's transactions across all their accounts, narrowed by the filter
    public List<Transaction> getUserHistory(Session session, long userId, TransactionFilter filter) {
        Session.requireEmployee(session);
        return transactions.find(filter.toBuilder().userId(userId).build());
    }

    private Account lockAccount(long accountId) {
        return accounts.findByIdForUpdate(accountId)
                .orElseThrow(() -> NotFoundException.of("Account", accountId));
    }

    private void saveAccount(Account account) {
        if (!accounts.update(account)) {
            throw new DataAccessException("Account " + account.getAccountId() + " could not be updated");
        }
    }

    private Account moveFunds(long fromAccountId, long toAccountId, BigDecimal amount, Transaction entry) {
        Account from;
        Account to;
        if (fromAccountId < toAccountId) {
            from = lockAccount(fromAccountId);
            to = lockAccount(toAccountId);
        } else {
            to = lockAccount(toAccountId);
            from = lockAccount(fromAccountId);
        }
        from.withdraw(amount);
        to.deposit(amount);
        saveAccount(from);
        saveAccount(to);
        transactions.insert(entry);
        return from;
    }

    private static void requireDifferent(long fromAccountId, long toAccountId) {
        if (fromAccountId == toAccountId) {
            throw new ValidationException("Cannot transfer to the same account");
        }
    }

    private static void requireAmount(BigDecimal amount) {
        if (amount == null || amount.signum() <= 0) {
            throw new ValidationException("Please enter an amount greater than 0");
        }
        if (amount.stripTrailingZeros().scale() > MAX_DECIMAL_PLACES) {
            throw new ValidationException("Amounts can have at most " + MAX_DECIMAL_PLACES + " decimal places");
        }
    }

    private static String requireReason(String reason, String action) {
        if (reason == null || reason.isBlank()) {
            throw new ValidationException("Please give a reason for " + action + " the account");
        }
        return ActivityService.requireNoteText(reason);
    }
}