package io.joshuasalcedo.accounting.domain.core.account;

import io.joshuasalcedo.accounting.domain.Side;

import java.util.Objects;
import java.util.Optional;

/**
 * How an account is classified: its {@link AccountType} and one of that type's
 * {@link DetailType}s. Always valid: the detail type must belong to the account type.
 *
 * @param accountType the account type, such as Cash and cash equivalents
 * @param detailType  the detail type, such as Savings; must be one of {@code accountType}'s
 */
public record AccountDetails(AccountType accountType, DetailType detailType) {

    public AccountDetails {
        validate(accountType, detailType);
    }

    /** The details for {@code detailType}, with the account type it belongs to. */
    public static AccountDetails of(DetailType detailType) {
        Objects.requireNonNull(detailType, "detailType");
        return new AccountDetails(detailType.type(), detailType);
    }

    /** Whether {@code accountType} and {@code detailType} make valid details, without throwing. */
    public static boolean isValid(AccountType accountType, DetailType detailType) {
        return accountType != null && detailType != null && detailType.type() == accountType;
    }

    /**
     * Checks that both are present and that {@code detailType} is one of {@code accountType}'s.
     *
     * @throws NullPointerException     if either is null
     * @throws IllegalArgumentException if the detail type belongs to another account type
     */
    public static void validate(AccountType accountType, DetailType detailType) {
        Objects.requireNonNull(accountType, "accountType");
        Objects.requireNonNull(detailType, "detailType");
        if (detailType.type() != accountType) {
            throw new IllegalArgumentException("Detail type " + detailType.displayName()
                    + " belongs to " + detailType.type().displayName()
                    + ", not " + accountType.displayName());
        }
    }

    public AccountCategory category() {
        return accountType.category();
    }

    /** Current or non-current; only asset and liability types have one. */
    public Optional<Term> term() {
        return accountType.term();
    }

    public boolean contra() {
        return detailType.contra();
    }

    /** The side that increases an account with these details: the category's, flipped if contra. */
    public Side normalSide() {
        Side side = category().normalSide();
        return contra() ? side.opposite() : side;
    }

    /** For example "Cash and cash equivalents / Savings". */
    public String displayName() {
        return accountType.displayName() + " / " + detailType.displayName();
    }
}
