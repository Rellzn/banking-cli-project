package com.group14.exception;

public class ValidationException extends BankingException {
    public ValidationException(String message) { super(message); }

    public ValidationException(String message, Throwable cause) { super(message, cause); }
}
