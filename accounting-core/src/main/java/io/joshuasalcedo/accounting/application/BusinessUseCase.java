package io.joshuasalcedo.accounting.application;

import io.joshuasalcedo.accounting.application.dto.TransactionRecord;
import io.joshuasalcedo.accounting.domain.DomainEvent;
import io.joshuasalcedo.accounting.domain.core.account.ChartOfAccountsId;
import io.joshuasalcedo.accounting.domain.core.journal.JournalEntry;
import io.joshuasalcedo.accounting.domain.core.journal.Posting;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;

/**
 * What the business services share: a change is one transaction in which the document changes, every consumer of what
 * it says happened does its part (the contact keeps track, a payment is made, the books are posted), and only once it
 * commits are the events published. A failure anywhere undoes all of it.
 */
abstract class BusinessUseCase {

    protected final AccountingPorts ports;
    protected final BusinessPorts business;
    protected final AccountingService accounting;

    protected BusinessUseCase(AccountingPorts ports, BusinessPorts business, AccountingService accounting) {
        this.ports = Objects.requireNonNull(ports, "ports");
        this.business = Objects.requireNonNull(business, "business");
        this.accounting = Objects.requireNonNull(accounting, "accounting");
    }

    /**
     * Runs {@code work} in one transaction. It adds the events it causes to the list it is given; they are published
     * once the transaction commits, never when it rolls back.
     */
    protected final <T> T change(Function<List<DomainEvent>, T> work) {
        AtomicReference<T> result = new AtomicReference<>();
        ports.unitOfWork().inTransaction(() -> {
            List<DomainEvent> events = new ArrayList<>(); // fresh on every attempt
            result.set(work.apply(events));
            List<DomainEvent> toPublish = List.copyOf(events);
            if (!toPublish.isEmpty()) {
                ports.unitOfWork().afterCommit(() -> ports.publisher().publishAll(toPublish));
            }
        });
        return result.get();
    }

    /** Books a posting in the books, under its key: booking the same key again books nothing. */
    protected final JournalEntry book(ChartOfAccountsId chartId, Posting posting) {
        return accounting.record(chartId, toRecord(posting));
    }

    /** Reverses what was booked under {@code key}, as of {@code date}; nothing when nothing was. */
    protected final void unbook(ChartOfAccountsId chartId, String key, LocalDate date, String reason) {
        accounting.recorded(chartId, key).ifPresent(entry -> accounting.voidEntry(chartId, entry.id(), date, reason));
    }

    static TransactionRecord toRecord(Posting posting) {
        List<TransactionRecord.Line> lines = posting.lines().stream()
                .map(l -> new TransactionRecord.Line(l.account(), l.side(), l.amount(), List.of())).toList();
        return new TransactionRecord(posting.key(), posting.date(), JournalEntry.fitDescription(posting.description()),
                                     posting.reference(), lines, posting.tags());
    }

    protected static IllegalArgumentException notFound(String what, Object id) {
        return new IllegalArgumentException("No " + what + " " + id);
    }
}
