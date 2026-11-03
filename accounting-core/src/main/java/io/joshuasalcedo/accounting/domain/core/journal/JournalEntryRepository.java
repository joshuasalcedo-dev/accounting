package io.joshuasalcedo.accounting.domain.core.journal;

import io.joshuasalcedo.accounting.domain.Repository;
import io.joshuasalcedo.accounting.domain.core.TransactionId;

import java.time.LocalDate;
import java.util.List;

/** Port for storing journal entries. */
public interface JournalEntryRepository extends Repository<JournalEntry, JournalEntryId> {

    /** Every entry created by one transaction; usually one, sometimes more. */
    List<JournalEntry> findByTransactionId(TransactionId transactionId);

    /** Every entry with this reference id, e.g. all entries for invoice "INV-0001". */
    List<JournalEntry> findByReferenceId(String referenceId);

    /** Entries on the books (posted or voided) dated from {@code from} to {@code to}, both included. Drafts are left out. */
    List<JournalEntry> findPosted(LocalDate from, LocalDate to);

    /** Entries on the books dated on or before {@code asOf}; what a ledger needs for balances on that date. */
    default List<JournalEntry> findPostedUpTo(LocalDate asOf) {
        return findPosted(LocalDate.MIN, asOf);
    }
}
