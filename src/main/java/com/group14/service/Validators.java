package com.group14.service;
import org.mindrot.jbcrypt.BCrypt;

import com.group14.exception.ValidationException;


public final class Validators {
    public static final int MAX_NAME_LENGTH = 60;
    public static final int MIN_PASSWORD_LENGTH = 8;
    public static final int MAX_PASSWORD_LENGTH = 60;

    private Validators() {}

    public static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    public static String requireText(String value, String label) {
        if (isBlank(value)) {
            throw new ValidationException(label + " is required");
        }
        String trimmed = value.trim();
        if (trimmed.length() > MAX_NAME_LENGTH) {
            throw new ValidationException(label + " must be at most " + MAX_NAME_LENGTH + " characters");
        }
        return trimmed;
    }

    public static String optionalText(String value, String label) {
        return isBlank(value) ? null : requireText(value, label);
    }

    public static void requirePassword(String password) {
        if (isBlank(password)) {
            throw new ValidationException("Password is required");
        }
        if (password.length() < MIN_PASSWORD_LENGTH || password.length() > MAX_PASSWORD_LENGTH) {
            throw new ValidationException("Password must be at between "+ MIN_PASSWORD_LENGTH + " and " + MAX_PASSWORD_LENGTH + " characters");
        }
    }

    /** False for a wrong password and for a stored value that isn't a BCrypt hash. */
    public static boolean passwordMatches(String password, String storedHash) {
        if (password == null || storedHash == null) {
            return false;
        }
        try {
            return BCrypt.checkpw(password, storedHash);
        } catch (IllegalArgumentException notABcryptHash) {
            return false;
        }
    }
}
