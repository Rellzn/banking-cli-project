package com.group14.service;

import java.math.BigDecimal;
import java.util.List;

import com.group14.dao.banking.AccountDao;
import com.group14.dao.banking.TransactionDao;
import com.group14.dao.banking.TransactionFilter;
import com.group14.dao.banking.TransactionRunner;
import com.group14.exception.DataAccessException;
import com.group14.exception.NotFoundException;
import com.group14.exception.ValidationException;
import com.group14.model.Account;
import com.group14.model.Transaction;
import com.group14.model.enums.AccountStatus;
import com.group14.model.enums.AccountType;

public class AccountService {

    private final AccountDao accounts;
    private final TransactionDao transactions;
    private final TransactionRunner tx;

    public AccountService(AccountDao accounts, TransactionDao transactions, TransactionRunner tx) {
        this.accounts = accounts;
        this.transactions = transactions;
        this.tx = tx;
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
        return tx.call(() -> {
            requireOwner(session, fromAccountId);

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
            transactions.insert(Transaction.transfer(fromAccountId, toAccountId, amount));
            return from;
        });
    }

    public Account closeAccount(Session session, long accountId) {
        Session.requireCustomer(session);
        return tx.call(() -> {
            requireOwner(session, accountId);
            Account account = lockAccount(accountId);
            account.close();
            saveAccount(account);
            return account;
        });
    }

    public List<Transaction> getHistory(Session session, long accountId) {
        Session.requireCustomer(session);
        requireOwner(session, accountId);
        return transactions.find(TransactionFilter.forAccount(accountId));
    }
    
    private void requireOwner(Session session, long accountId) {
        if (!accounts.isOwner(session.personId(), accountId)) {
            throw NotFoundException.of("Account", accountId);
        }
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

    private static void requireAmount(BigDecimal amount) {
        if (amount == null) {
            throw new ValidationException("Please enter an amount");
        }
    }
}