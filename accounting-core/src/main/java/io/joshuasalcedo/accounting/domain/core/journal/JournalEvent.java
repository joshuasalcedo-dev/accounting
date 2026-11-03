package io.joshuasalcedo.accounting.domain.core.journal;

import io.joshuasalcedo.accounting.domain.core.money.FiatCurrency;
import io.joshuasalcedo.accounting.domain.DomainEvent;
import io.joshuasalcedo.accounting.domain.core.TransactionId;
import io.joshuasalcedo.accounting.domain.core.account.ChartOfAccountsId;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/** Events raised by journal entries. */
public sealed interface JournalEvent extends DomainEvent {

    JournalEntryId entryId();

    /** The books the entry belongs to. */
    ChartOfAccountsId chartId();

    /**
     * The entry as it went on the books, lines included, so the audit log shows exactly which
     * accounts were debited and credited. {@code transactionId} and {@code referenceId} are null
     * when the entry has none; {@code reversalOf} is the voided entry when this entry is its
     * reversal, otherwise null.
     */
    record EntryPosted(JournalEntryId entryId, ChartOfAccountsId chartId, LocalDate date, String description,
                       JournalEntry.Kind kind, BigDecimal total, FiatCurrency currency,
                       TransactionId transactionId, String referenceId, JournalEntryId reversalOf,
                       List<JournalLine> lines, Instant occurredAt) implements JournalEvent {
        public EntryPosted {
            lines = List.copyOf(lines);
        }
    }

    /** The entry was cancelled by posting {@code reversalId}, its mirror image. */
    record EntryVoided(JournalEntryId entryId, ChartOfAccountsId chartId, JournalEntryId reversalId, String reason,
                       Instant occurredAt) implements JournalEvent {
    }
}
