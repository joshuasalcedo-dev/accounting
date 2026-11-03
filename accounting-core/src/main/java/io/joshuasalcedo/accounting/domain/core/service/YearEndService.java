package io.joshuasalcedo.accounting.domain.core.service;

import io.joshuasalcedo.accounting.domain.core.account.Account;
import io.joshuasalcedo.accounting.domain.core.account.AccountId;
import io.joshuasalcedo.accounting.domain.core.account.ChartOfAccounts;
import io.joshuasalcedo.accounting.domain.core.journal.JournalEntry;
import io.joshuasalcedo.accounting.domain.core.ledger.Balances;
import io.joshuasalcedo.accounting.domain.core.ledger.Ledger;
import io.joshuasalcedo.accounting.domain.core.ledger.YearEndClosing;

import java.time.LocalDate;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Closes and reopens a financial year. Works only on what it is given; the caller saves the chart
 * and the entries and publishes their events.
 */
public final class YearEndService {

    /**
     * A closed year.
     *
     * @param closingEntry the posted closing entry; empty if there was nothing to close
     */
    public record YearClosed(ChartOfAccounts chart, Optional<JournalEntry> closingEntry) {
    }

    /**
     * A reopened year.
     *
     * @param entries the voided closing entry and its reversal; empty if the year had none
     */
    public record YearReopened(ChartOfAccounts chart, List<JournalEntry> entries) {
        public YearReopened {
            entries = List.copyOf(entries);
        }
    }

    /**
     * Closes the year ending {@code yearEnd}: posts the closing entry into {@code retainedEarnings},
     * then closes the books through {@code yearEnd} so nothing more can be posted to that year.
     *
     * @param ledger every posted entry of the books through {@code yearEnd}
     * @throws IllegalStateException    if the books are already closed through {@code yearEnd} or later
     * @throws IllegalArgumentException if the ledger is another set of books, or the account cannot
     *                                  hold retained earnings
     */
    public YearClosed closeYear(ChartOfAccounts chart, Ledger ledger, LocalDate yearEnd, AccountId retainedEarnings) {
        return closeYear(chart, Objects.requireNonNull(ledger, "ledger").balances(), yearEnd, retainedEarnings);
    }

    /** As {@link #closeYear(ChartOfAccounts, Ledger, LocalDate, AccountId)}, from balances alone, e.g. a balance store's. */
    public YearClosed closeYear(ChartOfAccounts chart, Balances ledger, LocalDate yearEnd, AccountId retainedEarnings) {
        Objects.requireNonNull(chart, "chart");
        Objects.requireNonNull(ledger, "ledger");
        Objects.requireNonNull(yearEnd, "yearEnd");
        if (!ledger.chart().id().equals(chart.id())) {
            throw new IllegalArgumentException("The ledger belongs to another set of books");
        }
        if (chart.isClosed(yearEnd)) {
            throw new IllegalStateException("The books are already closed through "
                    + chart.closedThrough().orElseThrow() + "; reopen them to close " + yearEnd + " again");
        }
        Account account = chart.find(Objects.requireNonNull(retainedEarnings, "retainedEarnings"))
                .orElseThrow(() -> new IllegalArgumentException("Account " + retainedEarnings + " is not in the chart"));
        Optional<JournalEntry> closing = YearEndClosing.draft(ledger, yearEnd, account);
        closing.ifPresent(entry -> entry.post(chart));
        chart.closeBooksThrough(yearEnd);
        return new YearClosed(chart, closing);
    }

    /**
     * Reopens a closed year so it can be corrected: moves the closed date back to
     * {@code stillClosedThrough} and voids the year's closing entry, dated on the year end so the
     * year's balances come back exactly. Close the year again once it is corrected.
     *
     * @param closingEntry       the year's closing entry, or null if closing it posted none
     * @param stillClosedThrough the books stay closed through this date; null to reopen everything
     */
    public YearReopened reopenYear(ChartOfAccounts chart, LocalDate yearEnd, JournalEntry closingEntry,
                                   LocalDate stillClosedThrough, String reason) {
        Objects.requireNonNull(chart, "chart");
        Objects.requireNonNull(yearEnd, "yearEnd");
        if (stillClosedThrough != null && !stillClosedThrough.isBefore(yearEnd)) {
            throw new IllegalArgumentException("To reopen " + yearEnd + ", the books must stay closed only through an earlier date");
        }
        if (closingEntry != null && (!closingEntry.isClosing() || !closingEntry.date().equals(yearEnd))) {
            throw new IllegalArgumentException("Entry " + closingEntry.id().value() + " is not the closing entry of " + yearEnd);
        }
        chart.reopenBooks(stillClosedThrough);
        if (closingEntry == null) {
            return new YearReopened(chart, List.of());
        }
        JournalEntry reversal = closingEntry.voidEntry(chart, yearEnd, reason);
        return new YearReopened(chart, List.of(closingEntry, reversal));
    }
}
