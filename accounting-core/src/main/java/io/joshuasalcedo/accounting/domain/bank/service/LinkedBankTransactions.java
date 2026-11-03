package io.joshuasalcedo.accounting.domain.bank.service;

import io.joshuasalcedo.accounting.domain.bank.entity.BankTransaction;
import io.joshuasalcedo.accounting.domain.core.journal.JournalEntryId;

import java.util.List;

/**
 * Asks: which bank transactions were already added or matched to this journal entry? The
 * application answers it, e.g. with {@code bankTransactionRepository::findByJournalEntry}.
 */
@FunctionalInterface
public interface LinkedBankTransactions {

    List<BankTransaction> findByJournalEntry(JournalEntryId entryId);

    static LinkedBankTransactions none() {
        return entryId -> List.of();
    }
}
