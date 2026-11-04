package io.joshuasalcedo.accounting.domain.core.account;

import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * An account's identity in its books: its code, e.g. 10100 (five digits, not starting with 0; which codes an account
 * may use depends on its {@link AccountType}), and its own {@code id}, a UUID made once when the account is created.
 * Other data links to an account by that UUID, which never changes.
 *
 * <p>Two account ids are equal when their codes are: a code names one account in its books, so {@code new
 * AccountId("40100")} finds the account whatever its UUID. An id made from a code alone has no UUID yet; the
 * account gets one when it is created.
 *
 * @param value the account code
 * @param id    the account's own UUID, or null in an id made only to look an account up by its code
 */
public record AccountId(String value, UUID id) {

    public AccountId {
        Objects.requireNonNull(value, "value");
        if (!value.matches("[1-9][0-9]{4}")) {
            throw new IllegalArgumentException("Account id must be 5 digits, not starting with 0: " + value);
        }
    }

    /** An account by its code alone, e.g. to look it up or to post to it. */
    public AccountId(String value) {
        this(value, null);
    }

    /** The id of a new account: its code and a new UUID. */
    public static AccountId create(String code) {
        return new AccountId(code, UUID.randomUUID());
    }

    /** The same code with its UUID, e.g. as stored. */
    public AccountId withId(UUID id) {
        return new AccountId(value, Objects.requireNonNull(id, "id"));
    }

    /** The account's own UUID, if this id carries it. */
    public Optional<UUID> uuid() {
        return Optional.ofNullable(id);
    }

    /** The code as a number. */
    public int number() {
        return Integer.parseInt(value);
    }

    /** The account type whose code range holds this id. */
    public AccountType type() {
        return AccountType.forId(this);
    }

    /** Equal when the codes are equal: the code names one account in its books. */
    @Override
    public boolean equals(Object other) {
        return other instanceof AccountId that && value.equals(that.value);
    }

    @Override
    public int hashCode() {
        return value.hashCode();
    }

    @Override
    public String toString() {
        return value;
    }
}
