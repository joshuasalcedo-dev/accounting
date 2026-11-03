package io.joshuasalcedo.accounting.domain.bank.reconciliation;

import io.joshuasalcedo.accounting.domain.core.journal.JournalEntryId;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Objects;

/**
 * One journal entry as it shows on the bank's ledger account: what can be ticked off against the
 * statement.
 *
 * @param entryId     the journal entry
 * @param date        the entry's date
 * @param description the entry's description
 * @param amount      the entry's net effect on the bank's ledger account, in the account's own
 *                    currency: positive is money in (a debit), negative is money out (a credit)
 */
public record ReconciliationItem(JournalEntryId entryId, LocalDate date, String description, BigDecimal amount) {

    public ReconciliationItem {
        Objects.requireNonNull(entryId, "entryId");
        Objects.requireNonNull(date, "date");
        Objects.requireNonNull(description, "description");
        Objects.requireNonNull(amount, "amount");
        if (amount.signum() == 0) {
            throw new IllegalArgumentException("An item with no amount has nothing to reconcile");
        }
    }

    public boolean isMoneyIn() {
        return amount.signum() > 0;
    }
}
