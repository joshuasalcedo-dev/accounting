package io.joshuasalcedo.accounting.domain.bank.entity;

import java.util.Objects;
import java.util.UUID;

/** Identifies a bank account. Generated; never the real account number. */
public record BankAccountId(UUID value) {

    public BankAccountId {
        Objects.requireNonNull(value, "value");
    }

    public static BankAccountId newId() {
        return new BankAccountId(UUID.randomUUID());
    }
}
