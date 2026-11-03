package io.joshuasalcedo.accounting.application.repository;

import io.joshuasalcedo.accounting.domain.core.journal.JournalEntryId;
import io.joshuasalcedo.accounting.domain.core.journal.JournalEntry;
import io.joshuasalcedo.accounting.domain.core.TransactionId;
import io.joshuasalcedo.accounting.domain.core.account.ChartOfAccountsId;

import java.time.LocalDate;
import java.util.List;

/** Port for storing journal entries. Every lookup is within one set of books (one chart). */
public interface JournalEntryRepository extends Repository<JournalEntry, JournalEntryId> {

    /** Every entry created by one transaction; usually one, sometimes more. */
    List<JournalEntry> findByTransactionId(TransactionId transactionId);

    /** Every entry in the chart's books with this reference id, e.g. all entries for invoice "INV-0001". */
    List<JournalEntry> findByReferenceId(ChartOfAccountsId chartId, String referenceId);

    /** Entries on the books (posted or voided) dated from {@code from} to {@code to}, both included. Drafts are left out. */
    List<JournalEntry> findPosted(ChartOfAccountsId chartId, LocalDate from, LocalDate to);

    /** Entries on the books dated on or before {@code asOf}; what a ledger needs for balances on that date. */
    default List<JournalEntry> findPostedUpTo(ChartOfAccountsId chartId, LocalDate asOf) {
        return findPosted(chartId, LocalDate.MIN, asOf);
    }
}
