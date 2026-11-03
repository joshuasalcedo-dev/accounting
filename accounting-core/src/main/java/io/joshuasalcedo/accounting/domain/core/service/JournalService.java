package io.joshuasalcedo.accounting.domain.core.service;

import io.joshuasalcedo.accounting.domain.core.account.ChartOfAccounts;
import io.joshuasalcedo.accounting.domain.core.journal.JournalEntry;

import java.time.LocalDate;
import java.util.List;
import java.util.Objects;

/**
 * Posting and voiding journal entries, with the checks that need more than one entry. Works only
 * on the objects and lookups it is given; the caller loads, saves and publishes.
 */
public final class JournalService {

    /** A voided entry and its reversal. Both changed, so save both, then publish both's events. */
    public record Voided(JournalEntry original, JournalEntry reversal) {
        public List<JournalEntry> toSave() {
            return List.of(original, reversal);
        }
    }

    /**
     * Posts {@code entry} to {@code chart}. If it has a reference id, it refuses one already used by
     * another live entry in the same books, so the same invoice or receipt is not booked twice. A
     * voided entry and its reversal do not count, so a corrected entry can reuse the reference.
     *
     * @param sameReference finds entries with the same reference, e.g.
     *                      {@code journalEntryRepository::findByReferenceId}
     * @throws IllegalStateException if the reference is already used, or posting fails its checks
     * @see JournalEntry#post
     */
    public void post(ChartOfAccounts chart, JournalEntry entry, ReferenceLookup sameReference) {
        Objects.requireNonNull(chart, "chart");
        Objects.requireNonNull(entry, "entry");
        Objects.requireNonNull(sameReference, "sameReference");
        entry.referenceId().ifPresent(reference -> {
            for (JournalEntry other : sameReference.findByReferenceId(entry.chartId(), reference)) {
                boolean live = other.status() == JournalEntry.Status.POSTED && other.reversalOf().isEmpty();
                if (live && !other.id().equals(entry.id()) && other.chartId().equals(entry.chartId())) {
                    throw new IllegalStateException("Reference " + reference + " is already used by entry "
                            + other.id().value() + " (" + other.description() + ")");
                }
            }
        });
        entry.post(chart);
    }

    /**
     * Voids a posted entry by posting its mirror image dated {@code date}. A locked entry, e.g. one
     * cleared in a completed bank reconciliation, is refused.
     *
     * @param lock says whether the entry is locked; {@link EntryLock#none()} if nothing locks entries
     * @return both entries; save both
     * @throws IllegalStateException if the entry is locked, or voiding fails its checks
     * @see JournalEntry#voidEntry
     */
    public Voided voidEntry(ChartOfAccounts chart, JournalEntry entry, LocalDate date, String reason, EntryLock lock) {
        Objects.requireNonNull(entry, "entry");
        Objects.requireNonNull(lock, "lock");
        lock.reasonLocked(entry.id()).ifPresent(why -> {
            throw new IllegalStateException("Entry " + entry.id().value() + " cannot be voided: " + why);
        });
        JournalEntry reversal = entry.voidEntry(chart, date, reason);
        return new Voided(entry, reversal);
    }
}
