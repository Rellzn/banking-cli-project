package com.group14.dao.banking;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.Optional;
import java.util.Set;

import org.junit.jupiter.api.Test;

import com.group14.exception.ValidationException;
import com.group14.model.enums.TransactionType;

class TransactionFilterTest {

    @Test
    void defaults() {
        TransactionFilter f = TransactionFilter.builder().build();
        assertEquals(TransactionFilter.DEFAULT_LIMIT, f.getLimit());
        assertEquals(0, f.getOffset());
        assertTrue(f.isNewestFirst());
        assertTrue(f.getTypes().isEmpty());
        assertEquals(Optional.empty(), f.getAccountId());
        assertEquals(Optional.empty(), f.getUserId());
        assertEquals(Optional.empty(), f.getEmployeeInitiated());
    }

    @Test
    void forAccountSetsAccountId() {
        assertEquals(Optional.of(42L), TransactionFilter.forAccount(42L).getAccountId());
    }

    @Test
    void typesAreCollectedAndUnmodifiable() {
        TransactionFilter f = TransactionFilter.builder()
                .types(TransactionType.DEPOSIT, TransactionType.TRANSFER)
                .build();
        assertEquals(Set.of(TransactionType.DEPOSIT, TransactionType.TRANSFER), f.getTypes());
        assertThrows(UnsupportedOperationException.class, () -> f.getTypes().add(TransactionType.SERVICES));
    }

    @Test
    void limitMustBeInRange() {
        assertThrows(ValidationException.class, () -> TransactionFilter.builder().limit(0).build());
        assertThrows(ValidationException.class,
                () -> TransactionFilter.builder().limit(TransactionFilter.MAX_LIMIT + 1).build());
        assertDoesNotThrow(() -> TransactionFilter.builder().limit(1).build());
        assertDoesNotThrow(() -> TransactionFilter.builder().limit(TransactionFilter.MAX_LIMIT).build());
    }

    @Test
    void offsetMustNotBeNegative() {
        assertThrows(ValidationException.class, () -> TransactionFilter.builder().offset(-1).build());
    }

    @Test
    void fromMustBeBeforeTo() {
        OffsetDateTime now = OffsetDateTime.now();
        assertThrows(ValidationException.class, () -> TransactionFilter.builder().from(now).to(now).build());
        assertThrows(ValidationException.class,
                () -> TransactionFilter.builder().from(now).to(now.minusDays(1)).build());
        assertDoesNotThrow(() -> TransactionFilter.builder().from(now).to(now.plusDays(1)).build());
    }

    @Test
    void minAmountMustNotExceedMax() {
        assertThrows(ValidationException.class, () -> TransactionFilter.builder()
                .minAmount(BigDecimal.TEN).maxAmount(BigDecimal.ONE).build());
        assertDoesNotThrow(() -> TransactionFilter.builder()
                .minAmount(BigDecimal.ONE).maxAmount(BigDecimal.ONE).build());
    }

    @Test
    void specificEmployeeConflictsWithCustomerInitiated() {
        assertThrows(ValidationException.class, () -> TransactionFilter.builder()
                .initiatedByEmployeeId(5L).employeeInitiated(false).build());
        assertDoesNotThrow(() -> TransactionFilter.builder()
                .initiatedByEmployeeId(5L).employeeInitiated(true).build());
    }

    @Test
    void counterpartyMustDifferFromAccount() {
        assertThrows(ValidationException.class, () -> TransactionFilter.builder()
                .accountId(1L).counterpartyAccountId(1L).build());
    }

    @Test
    void toBuilderCopiesEveryField() {
        OffsetDateTime from = OffsetDateTime.now().minusDays(2);
        OffsetDateTime to = OffsetDateTime.now();
        TransactionFilter original = TransactionFilter.builder()
                .accountId(1L).userId(2L).counterpartyAccountId(3L)
                .types(TransactionType.WITHDRAWAL)
                .from(from).to(to)
                .minAmount(BigDecimal.ONE).maxAmount(BigDecimal.TEN)
                .initiatedByEmployeeId(9L).employeeInitiated(true)
                .limit(10).offset(20).newestFirst(false)
                .build();

        TransactionFilter copy = original.toBuilder().build();

        assertEquals(original.getAccountId(), copy.getAccountId());
        assertEquals(original.getUserId(), copy.getUserId());
        assertEquals(original.getCounterpartyAccountId(), copy.getCounterpartyAccountId());
        assertEquals(original.getTypes(), copy.getTypes());
        assertEquals(original.getFrom(), copy.getFrom());
        assertEquals(original.getTo(), copy.getTo());
        assertEquals(original.getMinAmount(), copy.getMinAmount());
        assertEquals(original.getMaxAmount(), copy.getMaxAmount());
        assertEquals(original.getInitiatedByEmployeeId(), copy.getInitiatedByEmployeeId());
        assertEquals(original.getEmployeeInitiated(), copy.getEmployeeInitiated());
        assertEquals(original.getLimit(), copy.getLimit());
        assertEquals(original.getOffset(), copy.getOffset());
        assertEquals(original.isNewestFirst(), copy.isNewestFirst());
    }

    @Test
    void toBuilderDoesNotMutateOriginal() {
        TransactionFilter original = TransactionFilter.forAccount(1L);
        original.toBuilder().userId(99L).types(TransactionType.DEPOSIT).build();
        assertEquals(Optional.empty(), original.getUserId());
        assertTrue(original.getTypes().isEmpty());
    }
}
