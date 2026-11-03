package io.joshuasalcedo.accounting.domain.core.ledger;

import io.joshuasalcedo.accounting.domain.Side;
import io.joshuasalcedo.accounting.domain.core.TransactionId;
import io.joshuasalcedo.accounting.domain.core.account.AccountId;
import io.joshuasalcedo.accounting.domain.core.journal.ForeignAmount;
import io.joshuasalcedo.accounting.domain.core.journal.JournalEntryId;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Objects;
import java.util.Optional;

/**
 * One journal line, seen from its account: what was posted to the account, when, and which
 * entry and transaction it came from.
 *
 * @param accountId     the account posted to
 * @param date          the journal entry's date
 * @param entryId       the journal entry
 * @param transactionId the transaction that created the entry; null for entries without one
 * @param referenceId   the entry's outside document number; null if it has none
 * @param description   the journal entry's description
 * @param side          debit or credit
 * @param amount        the amount in the base currency; always positive
 * @param foreign       the amount in the account's own currency; null for base-currency accounts
 */
public record LedgerPosting(AccountId accountId, LocalDate date, JournalEntryId entryId,
                            TransactionId transactionId, String referenceId, String description,
                            Side side, BigDecimal amount, ForeignAmount foreign) {

    public LedgerPosting {
        Objects.requireNonNull(accountId, "accountId");
        Objects.requireNonNull(date, "date");
        Objects.requireNonNull(entryId, "entryId");
        Objects.requireNonNull(description, "description");
        Objects.requireNonNull(side, "side");
        Objects.requireNonNull(amount, "amount");
        if (amount.signum() <= 0) {
            throw new IllegalArgumentException("Posting amount must be positive: " + amount);
        }
    }

    /** The transaction that created the entry, if any. */
    public Optional<TransactionId> transaction() {
        return Optional.ofNullable(transactionId);
    }

    /** The entry's outside document number, if any. */
    public Optional<String> reference() {
        return Optional.ofNullable(referenceId);
    }

    /** The amount in the account's own currency, if it is not the base currency. */
    public Optional<ForeignAmount> foreignAmount() {
        return Optional.ofNullable(foreign);
    }

    /** Whether the posting falls between {@code from} and {@code to}, both included. */
    public boolean isBetween(LocalDate from, LocalDate to) {
        return !date.isBefore(from) && !date.isAfter(to);
    }
}
