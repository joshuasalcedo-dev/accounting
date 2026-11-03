package io.joshuasalcedo.accounting.domain.bank;

import io.joshuasalcedo.accounting.domain.CreatedEvent;
import io.joshuasalcedo.accounting.domain.DomainEvent;
import io.joshuasalcedo.accounting.domain.bank.entity.BankAccountId;
import io.joshuasalcedo.accounting.domain.bank.entity.BankTransaction;
import io.joshuasalcedo.accounting.domain.bank.entity.BankTransactionId;
import io.joshuasalcedo.accounting.domain.core.journal.JournalEntryId;

import java.time.Instant;

/** Events about imported bank transactions. */
public sealed interface BankTransactionEvent extends DomainEvent {

    BankTransactionId id();

    BankAccountId bankAccountId();

    /** A statement line was imported and is waiting for review. */
    record BankTransactionImported(BankTransactionId id, BankAccountId bankAccountId,
                                   BankTransaction.Snapshot snapshot, Instant occurredAt)
            implements BankTransactionEvent, CreatedEvent<BankTransactionId, BankTransaction.Snapshot> {
    }

    /** It was added to the books as a new journal entry. */
    record BankTransactionAdded(BankTransactionId id, BankAccountId bankAccountId, JournalEntryId entryId,
                                Instant occurredAt) implements BankTransactionEvent {
    }

    /** It was matched to a journal entry that already existed. */
    record BankTransactionMatched(BankTransactionId id, BankAccountId bankAccountId, JournalEntryId entryId,
                                  Instant occurredAt) implements BankTransactionEvent {
    }

    /** It was left out of the books, e.g. a duplicate or a personal transaction. */
    record BankTransactionExcluded(BankTransactionId id, BankAccountId bankAccountId, String reason,
                                   Instant occurredAt) implements BankTransactionEvent {
    }

    /**
     * Its review was undone and it is waiting for review again. {@code previousEntryId} is the entry
     * it had been added or matched to, if any; an added entry should be voided.
     */
    record BankTransactionReopened(BankTransactionId id, BankAccountId bankAccountId,
                                   BankTransaction.Status previousStatus, JournalEntryId previousEntryId,
                                   Instant occurredAt) implements BankTransactionEvent {
    }
}
