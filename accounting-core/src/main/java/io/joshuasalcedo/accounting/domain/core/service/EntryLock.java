package io.joshuasalcedo.accounting.domain.core.service;

import io.joshuasalcedo.accounting.domain.core.journal.JournalEntryId;

import java.util.Optional;

/**
 * Asks: may this posted entry still be undone? Core does not know why an entry would be locked;
 * whoever locks it answers, e.g. a completed bank reconciliation.
 */
@FunctionalInterface
public interface EntryLock {

    /** Why the entry may not be voided or unlinked, or empty if it may. */
    Optional<String> reasonLocked(JournalEntryId entryId);

    static EntryLock none() {
        return entryId -> Optional.empty();
    }
}
