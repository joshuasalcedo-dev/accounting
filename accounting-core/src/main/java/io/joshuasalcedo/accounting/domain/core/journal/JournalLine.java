package io.joshuasalcedo.accounting.domain.core.journal;

import io.joshuasalcedo.accounting.domain.Side;
import io.joshuasalcedo.accounting.domain.core.account.AccountId;

import java.math.BigDecimal;
import java.util.Objects;
import java.util.Optional;

/**
 * One line of a journal entry: an amount debited or credited to one account. The amount is always
 * positive, in the entry's base currency; the side says which way it goes.
 *
 * @param accountId the account
 * @param amount    the amount in the base currency
 * @param side      debit or credit
 * @param foreign   the amount in the account's own currency, when that is not the base currency;
 *                  null for base-currency accounts
 */
public record JournalLine(AccountId accountId, BigDecimal amount, Side side, ForeignAmount foreign) {

    public JournalLine {
        Objects.requireNonNull(accountId, "accountId");
        Objects.requireNonNull(amount, "amount");
        Objects.requireNonNull(side, "side");
        if (amount.signum() <= 0) {
            throw new IllegalArgumentException("Amount must be positive: " + amount);
        }
    }

    /** A base-currency debit. */
    public static JournalLine debit(AccountId accountId, BigDecimal amount) {
        return new JournalLine(accountId, amount, Side.DEBIT, null);
    }

    /** A base-currency credit. */
    public static JournalLine credit(AccountId accountId, BigDecimal amount) {
        return new JournalLine(accountId, amount, Side.CREDIT, null);
    }

    /** The amount in the account's own currency, if it is not the base currency. */
    public Optional<ForeignAmount> foreignAmount() {
        return Optional.ofNullable(foreign);
    }
}
