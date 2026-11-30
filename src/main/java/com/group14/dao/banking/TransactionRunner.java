package com.group14.dao.banking;
import java.util.function.Supplier;

public interface TransactionRunner {

    /** Runs work in a transaction and returns its result. */
    <T> T call(Supplier<T> work);

    /** Runs work in a transaction. */
    void run(Runnable work);
}

