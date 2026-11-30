package com.group14.dao.banking;

import java.util.List;
import java.util.Optional;

import com.group14.model.Account;

public interface AccountDao {


    Account insert(Account newAccount);
    Optional<Account> findById(Long accountId);
    boolean update(Account account);
    Optional<Account> findByIdForUpdate(Long accountId);
    List<Account> findByUserId(Long userId);

    void linkUserToAccount(Long userId, Long accountId);

    //return true if a link existed and was removed
    boolean unlinkUserFromAccount(Long userId, Long accountId);
    boolean isOwner(Long userId, Long accountId);
}
