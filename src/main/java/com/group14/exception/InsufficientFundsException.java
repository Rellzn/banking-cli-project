package com.group14.exception;

public class InsufficientFundsException extends BankingException {
    public InsufficientFundsException(String message) { super(message); }

    public InsufficientFundsException(String message, Throwable cause) { super(message, cause); }

}
