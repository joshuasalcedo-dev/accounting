package io.joshuasalcedo.accounting.domain.core.ledger;

import io.joshuasalcedo.accounting.domain.Side;
import io.joshuasalcedo.accounting.domain.core.account.Account;
import io.joshuasalcedo.accounting.domain.core.account.AccountCategory;
import io.joshuasalcedo.accounting.domain.core.account.ChartOfAccounts;
import io.joshuasalcedo.accounting.domain.core.account.DetailType;
import io.joshuasalcedo.accounting.domain.core.journal.JournalEntry;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Objects;
import java.util.Optional;

/**
 * Drafts the year-end closing entry: every income and expense balance is emptied into retained
 * earnings, so the next year starts its income statement at zero. The income statement leaves the
 * closing entry out, so the closed year still shows its results.
 *
 * <p>It only drafts the entry. {@code YearEndService} posts it and closes the books.
 */
public final class YearEndClosing {

    private YearEndClosing() {
    }

    /**
     * Drafts the closing entry dated {@code yearEnd}: one line per income or expense account with
     * a balance, and one line on {@code retainedEarnings} for the year's net income or loss.
     * Balances from earlier years that were never closed are closed too.
     *
     * @param retainedEarnings an active equity account in the base currency, usually the one with
     *                         detail Retained earnings
     * @return the draft, or empty if no income or expense account has a balance
     */
    public static Optional<JournalEntry> draft(Ledger ledger, LocalDate yearEnd, Account retainedEarnings) {
        return draft(Objects.requireNonNull(ledger, "ledger").balances(), yearEnd, retainedEarnings);
    }

    /** As {@link #draft(Ledger, LocalDate, Account)}, from balances alone, e.g. a balance store's. */
    public static Optional<JournalEntry> draft(Balances ledger, LocalDate yearEnd, Account retainedEarnings) {
        Objects.requireNonNull(ledger, "balances");
        Objects.requireNonNull(yearEnd, "yearEnd");
        requireRetainedEarnings(ledger.chart(), retainedEarnings);
        ChartOfAccounts chart = ledger.chart();
        JournalEntry entry = JournalEntry.closing(chart, yearEnd, "Year-end closing through " + yearEnd);

        boolean any = false;
        for (Account account : chart.accounts()) {
            if (account.category() != AccountCategory.REVENUE && account.category() != AccountCategory.EXPENSE) {
                continue;
            }
            BigDecimal base = ledger.balance(account.id(), yearEnd);
            boolean foreign = !account.currency().equals(chart.baseCurrency());
            BigDecimal own = foreign ? ledger.foreignBalance(account.id(), yearEnd) : null;
            if (base.signum() == 0) {
                if (own != null && own.signum() != 0) {
                    throw new IllegalStateException("Account " + account + " has " + own.toPlainString() + " "
                            + account.currency().code() + " worth nothing in " + chart.baseCurrency().code()
                            + "; correct it before closing the year");
                }
                continue;
            }
            if (own != null && own.signum() != 0 && own.signum() != base.signum()) {
                throw new IllegalStateException("Account " + account + " has balances of opposite signs in "
                        + account.currency().code() + " and " + chart.baseCurrency().code() + "; correct it before closing the year");
            }
            // A positive balance sits on the normal side, so the closing line goes on the other side.
            Side side = base.signum() > 0 ? account.normalSide().opposite() : account.normalSide();
            entry.closeOut(account, side, base.abs(), own == null ? null : own.abs());
            any = true;
        }
        if (!any) {
            return Optional.empty();
        }
        BigDecimal net = entry.totalDebits().subtract(entry.totalCredits());
        if (net.signum() > 0) {
            entry.credit(retainedEarnings, net);          // a profit adds to retained earnings
        } else if (net.signum() < 0) {
            entry.debit(retainedEarnings, net.negate());  // a loss takes from it
        }
        return Optional.of(entry);
    }

    private static void requireRetainedEarnings(ChartOfAccounts chart, Account account) {
        Objects.requireNonNull(account, "retainedEarnings");
        if (chart.find(account.id()).isEmpty()) {
            throw new IllegalArgumentException("Account " + account + " is not in the chart");
        }
        if (account.category() != AccountCategory.EQUITY) {
            throw new IllegalArgumentException("The year's result is closed into equity; " + account + " is "
                    + account.category().singular());
        }
        if (account.detailType().contra() || account.detailType() == DetailType.OwnersEquity.OPENING_BALANCE_EQUITY) {
            throw new IllegalArgumentException(account + " cannot hold retained earnings");
        }
        if (!account.currency().equals(chart.baseCurrency())) {
            throw new IllegalArgumentException(account + " must be in the base currency " + chart.baseCurrency().code());
        }
    }
}
