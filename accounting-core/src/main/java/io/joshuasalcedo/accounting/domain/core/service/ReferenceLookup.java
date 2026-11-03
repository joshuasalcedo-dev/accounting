package io.joshuasalcedo.accounting.domain.core.service;

import io.joshuasalcedo.accounting.domain.core.account.ChartOfAccountsId;
import io.joshuasalcedo.accounting.domain.core.journal.JournalEntry;

import java.util.List;

/**
 * Asks: which entries in these books already use this reference id? The application answers it,
 * e.g. with {@code journalEntryRepository::findByReferenceId}.
 */
@FunctionalInterface
public interface ReferenceLookup {

    List<JournalEntry> findByReferenceId(ChartOfAccountsId chartId, String referenceId);

    /** For when no entry has a reference yet. */
    static ReferenceLookup none() {
        return (chartId, referenceId) -> List.of();
    }
}
