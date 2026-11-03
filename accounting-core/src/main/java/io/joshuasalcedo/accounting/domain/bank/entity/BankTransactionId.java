package io.joshuasalcedo.accounting.domain.bank.entity;

import java.util.Objects;
import java.util.UUID;

/** Identifies an imported bank transaction. */
public record BankTransactionId(UUID value) {

    public BankTransactionId {
        Objects.requireNonNull(value, "value");
    }

    public static BankTransactionId newId() {
        return new BankTransactionId(UUID.randomUUID());
    }
}
