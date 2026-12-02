package com.group14.service;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mindrot.jbcrypt.BCrypt;

import com.group14.exception.ValidationException;

class ValidatorsTest {

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {" ", "\t\n"})
    void isBlankForNullEmptyAndWhitespace(String value) {
        assertTrue(Validators.isBlank(value));
    }

    @Test
    void isBlankFalseForText() {
        assertFalse(Validators.isBlank(" a "));
    }

    @Test
    void requireTextTrims() {
        assertEquals("Ada", Validators.requireText("  Ada  ", "First name"));
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"   "})
    void requireTextRejectsBlank(String value) {
        ValidationException e = assertThrows(ValidationException.class,
                () -> Validators.requireText(value, "First name"));
        assertEquals("First name is required", e.getMessage());
    }

    @Test
    void requireTextEnforcesMaxLengthAfterTrimming() {
        String max = "a".repeat(Validators.MAX_NAME_LENGTH);
        assertEquals(max, Validators.requireText("  " + max + "  ", "Username"));
        assertThrows(ValidationException.class, () -> Validators.requireText(max + "a", "Username"));
    }

    @Test
    void optionalTextReturnsNullForBlank() {
        assertNull(Validators.optionalText(null, "Last name"));
        assertNull(Validators.optionalText("  ", "Last name"));
        assertEquals("Smith", Validators.optionalText(" Smith ", "Last name"));
    }

    @Test
    void optionalTextStillEnforcesMaxLength() {
        assertThrows(ValidationException.class,
                () -> Validators.optionalText("a".repeat(Validators.MAX_NAME_LENGTH + 1), "Last name"));
    }

    @Test
    void requirePasswordChecksPresenceAndLength() {
        assertThrows(ValidationException.class, () -> Validators.requirePassword(null));
        assertThrows(ValidationException.class, () -> Validators.requirePassword("   "));
        assertThrows(ValidationException.class, () -> Validators.requirePassword("short12"));
        assertDoesNotThrow(() -> Validators.requirePassword("longenough"));
    }

    @Test
    void passwordMatchesAgainstBcryptHash() {
        String hash = BCrypt.hashpw("correct-horse", BCrypt.gensalt(4));
        assertTrue(Validators.passwordMatches("correct-horse", hash));
        assertFalse(Validators.passwordMatches("wrong-horse", hash));
    }

    @Test
    void passwordMatchesFalseForNullsAndNonBcryptValues() {
        assertFalse(Validators.passwordMatches(null, "x"));
        assertFalse(Validators.passwordMatches("x", null));
        assertFalse(Validators.passwordMatches("plaintext", "plaintext"));
    }
}
