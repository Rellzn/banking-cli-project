package com.group14.dao.banking;

import java.util.List;
import java.util.Optional;

import com.group14.model.Transaction;


public interface TransactionDao {
    Transaction insert(Transaction newTransaction);
    Optional<Transaction> findById(Long transactionId);

    List<Transaction> find(TransactionFilter filter);

}
