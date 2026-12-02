package com.group14.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.util.Optional;

import org.junit.jupiter.api.Test;

import com.group14.exception.ValidationException;
import com.group14.model.enums.TransactionType;

class TransactionTest {

    private static final BigDecimal TEN = BigDecimal.TEN;

    @Test
    void depositFactoryHasNoRelatedAccount() {
        Transaction t = Transaction.deposit(1L, TEN);
        assertEquals(TransactionType.DEPOSIT, t.getType());
        assertEquals(1L, t.getAccountId());
        assertEquals(TEN, t.getQuantity());
        assertEquals(Optional.empty(), t.getRelatedAccountId());
        assertFalse(t.isEmployeeInitiated());
    }

    @Test
    void withdrawalFactoryHasNoRelatedAccount() {
        Transaction t = Transaction.withdrawal(1L, TEN);
        assertEquals(TransactionType.WITHDRAWAL, t.getType());
        assertEquals(Optional.empty(), t.getRelatedAccountId());
    }

    @Test
    void servicesFactoryRecordsEmployee() {
        Transaction t = Transaction.services(1L, TEN, 99L);
        assertEquals(TransactionType.SERVICES, t.getType());
        assertEquals(Optional.of(99L), t.getInitiatedByEmployeeId());
        assertTrue(t.isEmployeeInitiated());
    }

    @Test
    void transferFactoryHasRelatedAccount() {
        Transaction t = Transaction.transfer(1L, 2L, TEN);
        assertEquals(TransactionType.TRANSFER, t.getType());
        assertEquals(1L, t.getAccountId());
        assertEquals(Optional.of(2L), t.getRelatedAccountId());
        assertFalse(t.isEmployeeInitiated());
    }

    @Test
    void wireIsEmployeeInitiatedTransfer() {
        Transaction t = Transaction.wire(1L, 2L, TEN, 50L);
        assertEquals(TransactionType.TRANSFER, t.getType());
        assertEquals(Optional.of(50L), t.getInitiatedByEmployeeId());
        assertTrue(t.isEmployeeInitiated());
    }

    @Test
    void wireRequiresEmployeeId() {
        assertThrows(NullPointerException.class, () -> Transaction.wire(1L, 2L, TEN, null));
    }

    @Test
    void rejectsNonPositiveQuantity() {
        assertThrows(ValidationException.class, () -> Transaction.transfer(1L, 2L, BigDecimal.ZERO));
        assertThrows(ValidationException.class, () -> Transaction.transfer(1L, 2L, new BigDecimal("-5")));
    }

    @Test
    void rejectsMoreThanFourDecimalPlaces() {
        assertThrows(ValidationException.class, () -> Transaction.transfer(1L, 2L, new BigDecimal("1.00001")));
    }

    @Test
    void transferRequiresRelatedAccount() {
        assertThrows(ValidationException.class,
                () -> new Transaction(null, 1L, TransactionType.TRANSFER, TEN, null, null, null));
    }

    @Test
    void nonTransferMustNotHaveRelatedAccount() {
        assertThrows(ValidationException.class,
                () -> new Transaction(null, 1L, TransactionType.DEPOSIT, TEN, 2L, null, null));
    }

    @Test
    void cannotTransferToSameAccount() {
        assertThrows(ValidationException.class, () -> Transaction.transfer(1L, 1L, TEN));
    }

    @Test
    void rejectsNullTypeOrQuantity() {
        assertThrows(NullPointerException.class,
                () -> new Transaction(null, 1L, null, TEN, null, null, null));
        assertThrows(NullPointerException.class,
                () -> new Transaction(null, 1L, TransactionType.TRANSFER, null, 2L, null, null));
    }

    @Test
    void equalityIsById() {
        Transaction a = new Transaction(5L, 1L, TransactionType.TRANSFER, TEN, 2L, null, null);
        Transaction b = new Transaction(5L, 3L, TransactionType.TRANSFER, BigDecimal.ONE, 4L, null, null);
        assertEquals(a, b);
        assertEquals(a.hashCode(), b.hashCode());
        assertNotEquals(Transaction.transfer(1L, 2L, TEN), Transaction.transfer(1L, 2L, TEN));
    }
}
