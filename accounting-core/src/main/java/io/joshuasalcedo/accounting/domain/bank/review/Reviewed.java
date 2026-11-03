package io.joshuasalcedo.accounting.domain.bank.review;

import io.joshuasalcedo.accounting.domain.bank.entity.BankTransaction;
import io.joshuasalcedo.accounting.domain.core.journal.JournalEntry;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * What a review changed.
 *
 * @param transaction the reviewed bank transaction
 * @param entries     the journal entries made or changed: a new entry, or a voided entry and its reversal
 */
public record Reviewed(BankTransaction transaction, List<JournalEntry> entries) {
    public Reviewed {
        Objects.requireNonNull(transaction, "transaction");
        entries = List.copyOf(entries);
    }

    /** The new journal entry, when the transaction was added. */
    public Optional<JournalEntry> entry() {
        return entries.stream().filter(e -> e.status() == JournalEntry.Status.POSTED && e.reversalOf().isEmpty())
                .findFirst();
    }

    /** Everything that changed, to save: the entries, then the transaction. */
    public List<Object> toSave() {
        return java.util.stream.Stream.concat(entries.stream(), java.util.stream.Stream.of(transaction)).map(o -> (Object) o).toList();
    }
}
