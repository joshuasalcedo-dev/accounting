package io.joshuasalcedo.accounting.domain.bank.reconciliation;

import io.joshuasalcedo.accounting.domain.CreatedEvent;
import io.joshuasalcedo.accounting.domain.DomainEvent;
import io.joshuasalcedo.accounting.domain.bank.entity.BankAccountId;
import io.joshuasalcedo.accounting.domain.core.journal.JournalEntryId;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Set;

/**
 * Events about reconciliations. Ticking items on and off is work in progress and raises no event;
 * only starting, completing and undoing do.
 */
public sealed interface ReconciliationEvent extends DomainEvent {

    ReconciliationId id();

    BankAccountId bankAccountId();

    record ReconciliationStarted(ReconciliationId id, BankAccountId bankAccountId, Reconciliation.Snapshot snapshot,
                                 Instant occurredAt)
            implements ReconciliationEvent, CreatedEvent<ReconciliationId, Reconciliation.Snapshot> {
    }

    /** The statement agreed with the books; {@code clearedEntries} are now locked. */
    record ReconciliationCompleted(ReconciliationId id, BankAccountId bankAccountId, LocalDate statementDate,
                                   BigDecimal endingBalance, Set<JournalEntryId> clearedEntries, Instant occurredAt)
            implements ReconciliationEvent {
        public ReconciliationCompleted {
            clearedEntries = Set.copyOf(clearedEntries);
        }
    }

    /** A completed reconciliation was opened again; its entries are no longer locked. */
    record ReconciliationUndone(ReconciliationId id, BankAccountId bankAccountId, String reason, Instant occurredAt)
            implements ReconciliationEvent {
    }
}
