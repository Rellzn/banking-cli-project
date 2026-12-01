package com.group14.dao.banking;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumSet;
import java.util.Optional;
import java.util.Set;

import com.group14.exception.ValidationException;
import com.group14.model.enums.TransactionType;

public final class TransactionFilter {
    public static final int DEFAULT_LIMIT = 50;
    public static final int MAX_LIMIT = 500;

    private final Long accountId;
    private final Long userId;
    private final Long counterpartyAccountId;
    private final Set<TransactionType> types;
    private final OffsetDateTime from;
    private final OffsetDateTime to;
    private final BigDecimal minAmount;
    private final BigDecimal maxAmount;
    private final Long initiatedByEmployeeId;
    private final Boolean employeeInitiated;
    private final int limit;
    private final int offset;
    private final boolean newestFirst;

    private TransactionFilter(Builder b) {
        this.accountId = b.accountId;
        this.userId = b.userId;
        this.counterpartyAccountId = b.counterpartyAccountId;
        // b.types is always an EnumSet at runtime, so copyOf is safe even when empty.
        this.types = Collections.unmodifiableSet(EnumSet.copyOf(b.types));
        this.from = b.from;
        this.to = b.to;
        this.minAmount = b.minAmount;
        this.maxAmount = b.maxAmount;
        this.initiatedByEmployeeId = b.initiatedByEmployeeId;
        this.employeeInitiated = b.employeeInitiated;
        this.limit = b.limit;
        this.offset = b.offset;
        this.newestFirst = b.newestFirst;
    }

    public Builder toBuilder() {
        Builder b = new Builder();
        b.accountId = accountId;
        b.userId = userId;
        b.counterpartyAccountId = counterpartyAccountId;
        b.types.addAll(types);
        b.from = from;
        b.to = to;
        b.minAmount = minAmount;
        b.maxAmount = maxAmount;
        b.initiatedByEmployeeId = initiatedByEmployeeId;
        b.employeeInitiated = employeeInitiated;
        b.limit = limit;
        b.offset = offset;
        b.newestFirst = newestFirst;
        return b;
    }

    public static Builder builder() {
        return new Builder();
    }

    public static TransactionFilter forAccount(Long accountId) {
        return builder().accountId(accountId).build();
    }

    public Optional<Long> getAccountId() { return Optional.ofNullable(accountId); }
    public Optional<Long> getUserId() {return Optional.ofNullable(userId); }
    public Optional<Long> getCounterpartyAccountId() {return Optional.ofNullable(counterpartyAccountId); }
    public Set<TransactionType> getTypes() { return types; }
    
    /** Inclusive lower bound on created_at. */
    public Optional<OffsetDateTime> getFrom() { return Optional.ofNullable(from); }
    /** Exclusive upper bound on created_at. */
    public Optional<OffsetDateTime> getTo() { return Optional.ofNullable(to); }
    public Optional<BigDecimal> getMinAmount() { return Optional.ofNullable(minAmount); }
    public Optional<BigDecimal> getMaxAmount() { return Optional.ofNullable(maxAmount); }
    public Optional<Long> getInitiatedByEmployeeId() { return Optional.ofNullable(initiatedByEmployeeId); }

    /** true = only employee-initiated, false = only customer-initiated, empty = either*/
    public Optional<Boolean> getEmployeeInitiated() { return Optional.ofNullable(employeeInitiated); }
    public int getLimit() { return limit; }
    public int getOffset() { return offset; }
    public boolean isNewestFirst() { return newestFirst; }

    public static final class Builder { 
        private Long accountId;
        private Long userId;
        private Long counterpartyAccountId;
        private final Set<TransactionType> types = EnumSet.noneOf(TransactionType.class);
        private OffsetDateTime from;
        private OffsetDateTime to;
        private BigDecimal minAmount;
        private BigDecimal maxAmount;
        private Long initiatedByEmployeeId;
        private Boolean employeeInitiated;
        private int limit = DEFAULT_LIMIT;
        private int offset = 0;
        private boolean newestFirst = true;

        private Builder() {}

        public Builder accountId(Long accountId) {this.accountId = accountId; return this; }
        public Builder userId(Long userId) { this.userId = userId; return this; }
        public Builder counterpartyAccountId(Long id) { this.counterpartyAccountId = id; return this; }

        public Builder types(TransactionType... values) {
            this.types.addAll(Arrays.asList(values));
            return this;
        }
        
        public Builder from(OffsetDateTime from) {this.from = from; return this; }
        public Builder to(OffsetDateTime to) {this.to = to; return this; }
        public Builder minAmount(BigDecimal minAmount) {this.minAmount = minAmount; return this; }
        public Builder maxAmount(BigDecimal maxAmount) {this.maxAmount = maxAmount; return this; }
        public Builder initiatedByEmployeeId(Long id) {this.initiatedByEmployeeId = id; return this; }
        public Builder employeeInitiated(Boolean flag) {this.employeeInitiated = flag; return this; }
        public Builder limit(int limit) {this.limit = limit; return this; }
        public Builder offset(int offset) { this.offset = offset; return this; }
        public Builder newestFirst(boolean newestFirst) { this.newestFirst = newestFirst; return this; }
        
        public TransactionFilter build() {
            if (limit < 1 || limit > MAX_LIMIT) {
                throw new ValidationException("Limit must be between 1 and " + MAX_LIMIT);
            }
            if (offset < 0) {
                throw new ValidationException("Offset must not be negative");
            }
            if (from != null && to != null && !from.isBefore(to)) {
                throw new ValidationException("Start date must be before end date");
            }
            if (minAmount != null && maxAmount != null && minAmount.compareTo(maxAmount) > 0) {
                throw new ValidationException("Minimum amount must not exceed maximum amount");
            }
            if (initiatedByEmployeeId != null && Boolean.FALSE.equals(employeeInitiated)) {
                throw new ValidationException(
                        "Cannot filter by a specific employee and customer-initiated at once");
            }
            if (counterpartyAccountId != null && counterpartyAccountId.equals(accountId)) {
                throw new ValidationException("The other account must differ from the selected account");
            }
            return new TransactionFilter(this);
        }

    }
}
