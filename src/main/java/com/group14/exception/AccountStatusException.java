package com.group14.exception;

public class AccountStatusException extends BankingException {
    public AccountStatusException(String message) {super(message);}
    public AccountStatusException(String message, Throwable cause) { super(message, cause); }
}
