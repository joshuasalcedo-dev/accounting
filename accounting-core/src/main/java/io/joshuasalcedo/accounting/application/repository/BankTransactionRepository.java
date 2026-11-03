package io.joshuasalcedo.accounting.application.repository;

import io.joshuasalcedo.accounting.domain.bank.entity.BankAccountId;
import io.joshuasalcedo.accounting.domain.bank.entity.BankTransaction;
import io.joshuasalcedo.accounting.domain.bank.entity.BankTransactionId;
import io.joshuasalcedo.accounting.domain.core.journal.JournalEntryId;

import java.time.LocalDate;
import java.util.List;

/** Port for storing imported bank transactions. Import keys are unique within a bank account. */
public interface BankTransactionRepository extends Repository<BankTransaction, BankTransactionId> {

    /** Whether a line with this import key was already imported into the bank account. */
    boolean existsByImportKey(BankAccountId bankAccountId, String importKey);

    /** The bank account's transactions still waiting for review, oldest first. */
    List<BankTransaction> findForReview(BankAccountId bankAccountId);

    /** The bank account's transactions dated from {@code from} to {@code to}, both included. */
    List<BankTransaction> findByBankAccount(BankAccountId bankAccountId, LocalDate from, LocalDate to);

    /** The transactions added or matched to a journal entry. */
    List<BankTransaction> findByJournalEntry(JournalEntryId entryId);
}
