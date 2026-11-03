package io.joshuasalcedo.accounting.domain.core.account;

import java.util.Objects;

/**
 * The account code, e.g. 10100: five digits, not starting with 0. Which codes an account may
 * use depends on its {@link AccountType}.
 */
public record AccountId(String value) {
    public AccountId {
        Objects.requireNonNull(value, "value");
        if (!value.matches("[1-9][0-9]{4}")) {
            throw new IllegalArgumentException("Account id must be 5 digits, not starting with 0: " + value);
        }
    }

    /** The code as a number. */
    public int number() {
        return Integer.parseInt(value);
    }

    /** The account type whose code range holds this id. */
    public AccountType type() {
        return AccountType.forId(this);
    }

    @Override
    public String toString() {
        return value;
    }
}
