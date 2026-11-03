package io.joshuasalcedo.accounting.application.repository;

import io.joshuasalcedo.accounting.domain.bank.entity.BankAccountId;
import io.joshuasalcedo.accounting.domain.bank.reconciliation.Reconciliation;
import io.joshuasalcedo.accounting.domain.bank.reconciliation.ReconciliationId;
import io.joshuasalcedo.accounting.domain.core.journal.JournalEntryId;

import java.util.List;
import java.util.Optional;
import java.util.Set;

/** Port for storing bank reconciliations. */
public interface ReconciliationRepository extends Repository<Reconciliation, ReconciliationId> {

    /** The bank account's reconciliation with the latest statement date, in progress or completed. */
    Optional<Reconciliation> findLatest(BankAccountId bankAccountId);

    /** Every reconciliation of the bank account, oldest statement first. */
    List<Reconciliation> findByBankAccount(BankAccountId bankAccountId);

    /** The completed reconciliations that cleared this entry. */
    List<Reconciliation> findCompletedByEntry(JournalEntryId entryId);

    /**
     * Every entry the bank account's completed reconciliations cleared, in one go: what can no
     * longer be ticked in a new reconciliation.
     */
    Set<JournalEntryId> findReconciledEntries(BankAccountId bankAccountId);
}
