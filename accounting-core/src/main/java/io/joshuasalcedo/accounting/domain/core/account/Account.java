package io.joshuasalcedo.accounting.domain.core.account;

import io.joshuasalcedo.accounting.domain.core.money.Currency;
import io.joshuasalcedo.accounting.domain.Side;

import java.util.Objects;
import java.util.Optional;

/**
 * A ledger account. It never changes: {@link #renamed} and the like return a new copy, which
 * the chart of accounts stores and records an event for.
 */
public final class Account {

    private final AccountId id;
    private final AccountDetails details;
    private final String name;
    private final Currency currency;
    private final boolean active;
    private final AccountId parentId; // null for a top-level account

    private Account(AccountId id, AccountDetails details, String name, Currency currency,
                    boolean active, AccountId parentId) {
        Objects.requireNonNull(id, "id");
        // every account has its own UUID: a new one gets it here, a stored one brings it back
        this.id = id.id() == null ? id.withId(java.util.UUID.randomUUID()) : id;
        this.details = Objects.requireNonNull(details, "details");
        this.currency = Objects.requireNonNull(currency, "currency");
        if (currency.isUnknown()) {
            throw new IllegalArgumentException("Account " + id + " needs a real currency, not " + currency);
        }
        this.name = requireName(name);
        this.active = active;
        this.parentId = parentId;
        if (!details.accountType().accepts(id)) {
            throw new IllegalArgumentException("Account id " + id + " is a " + id.type().displayName()
                    + " code, but " + details.detailType().displayName() + " is a "
                    + details.accountType().displayName() + " detail type; use "
                    + details.accountType().codeRange());
        }
        if (id.equals(parentId)) {
            throw new IllegalArgumentException("Account " + id + " cannot be its own parent");
        }
    }

    // ---- creating

    /** A new, active, top-level account. Use the chart's addUnder to give it a parent. */
    public static Account create(AccountId id, AccountDetails details, String name, Currency currency) {
        return new Account(id, details, name, currency, true, null);
    }

    /** Same as above, with the account type taken from {@code detailType}. */
    public static Account create(AccountId id, DetailType detailType, String name, Currency currency) {
        return create(id, AccountDetails.of(detailType), name, currency);
    }

    /**
     * Rebuilds a stored account as it was: active or not, with or without a parent. Runs the same
     * checks as {@link #create}. Used by storage and {@link ChartOfAccounts#restore}.
     */
    public static Account restore(AccountId id, AccountDetails details, String name, Currency currency,
                                  boolean active, AccountId parentId) {
        return new Account(id, details, name, currency, active, parentId);
    }

    /** A new, active, top-level account named after its detail type. */
    public static Account create(AccountId id, DetailType detailType, Currency currency) {
        return create(id, detailType, detailType.displayName(), currency);
    }

    // ---- copies with one change

    public Account renamed(String newName) {
        return new Account(id, details, requireName(newName), currency, active, parentId);
    }

    public Account deactivated() {
        return new Account(id, details, name, currency, false, parentId);
    }

    public Account reactivated() {
        return new Account(id, details, name, currency, true, parentId);
    }

    public Account withParent(AccountId newParentId) {
        return new Account(id, details, name, currency, active,
                Objects.requireNonNull(newParentId, "parentId"));
    }

    private static String requireName(String name) {
        Objects.requireNonNull(name, "name");
        if (name.isBlank()) {
            throw new IllegalArgumentException("Account name must not be blank");
        }
        return name;
    }

    // ---- queries

    public AccountId id() { return id; }

    /** The account type and detail type. */
    public AccountDetails details() { return details; }

    public String name() { return name; }

    public Currency currency() { return currency; }

    /** Whether the account can take new postings. */
    public boolean isActive() { return active; }

    /** The account this one sits under, if any. A parent can take postings too. */
    public Optional<AccountId> parentId() { return Optional.ofNullable(parentId); }

    public AccountType type() { return details.accountType(); }

    public DetailType detailType() { return details.detailType(); }

    public AccountCategory category() { return details.category(); }

    /** The side that increases this account: its category's side, flipped for a contra detail. */
    public Side normalSide() { return details.normalSide(); }

    @Override
    public String toString() {
        return id + " " + name;
    }
}
