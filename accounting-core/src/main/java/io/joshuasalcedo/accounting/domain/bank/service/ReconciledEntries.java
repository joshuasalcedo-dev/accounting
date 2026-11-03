package io.joshuasalcedo.accounting.domain.bank.service;

import io.joshuasalcedo.accounting.domain.bank.reconciliation.Reconciliation;
import io.joshuasalcedo.accounting.domain.bank.entity.BankAccountId;
import io.joshuasalcedo.accounting.domain.core.journal.JournalEntryId;
import io.joshuasalcedo.accounting.domain.core.service.EntryLock;

import java.util.List;
import java.util.Optional;

/**
 * Asks: which completed reconciliations cleared this journal entry? The application answers it,
 * e.g. with {@code reconciliationRepository::findCompletedByEntry}. A transfer between two of your
 * bank accounts can be cleared once by each of them.
 */
@FunctionalInterface
public interface ReconciledEntries {

    List<Reconciliation> findCompletedByEntry(JournalEntryId entryId);

    static ReconciledEntries none() {
        return entryId -> List.of();
    }

    /** The completed reconciliation of {@code bankAccountId} that cleared the entry, if any. */
    default Optional<Reconciliation> find(JournalEntryId entryId, BankAccountId bankAccountId) {
        return findCompletedByEntry(entryId).stream()
                .filter(r -> r.isCompleted() && r.bankAccountId().equals(bankAccountId))
                .findFirst();
    }

    /** Locks every reconciled entry, so it cannot be voided or have its bank transaction reopened. */
    default EntryLock asEntryLock() {
        return entryId -> findCompletedByEntry(entryId).stream()
                .filter(Reconciliation::isCompleted)
                .findFirst()
                .map(r -> "it is reconciled on the statement ending " + r.statementDate()
                        + "; undo that reconciliation first");
    }
}
