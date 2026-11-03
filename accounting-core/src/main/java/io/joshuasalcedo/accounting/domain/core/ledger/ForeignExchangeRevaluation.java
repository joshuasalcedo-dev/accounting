package io.joshuasalcedo.accounting.domain.core.ledger;

import io.joshuasalcedo.accounting.domain.Side;
import io.joshuasalcedo.accounting.domain.core.account.Account;
import io.joshuasalcedo.accounting.domain.core.account.AccountType;
import io.joshuasalcedo.accounting.domain.core.account.ChartOfAccounts;
import io.joshuasalcedo.accounting.domain.core.journal.JournalEntry;
import io.joshuasalcedo.accounting.domain.core.money.ExchangeRates;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Revalues foreign-currency balances at the closing rate (IAS 21). Cash, receivables and payables
 * kept in another currency are worth a different amount in the base currency when the rate
 * moves; the difference is an unrealised exchange gain or loss.
 *
 * <p>It only drafts the entry. The caller reviews it, posts it and saves it.
 */
public final class ForeignExchangeRevaluation {

    /**
     * Monetary account types: money, or a right or duty to receive or pay a fixed amount of money.
     * Only these are revalued; inventory, equipment and the like stay at the rate they were bought at.
     */
    public static final Set<AccountType> MONETARY_TYPES = Set.of(
            AccountType.CASH_AND_CASH_EQUIVALENTS, AccountType.ACCOUNTS_RECEIVABLE,
            AccountType.ACCOUNTS_PAYABLE, AccountType.CREDIT_CARD,
            AccountType.CURRENT_LIABILITIES, AccountType.NON_CURRENT_LIABILITIES);

    private ForeignExchangeRevaluation() {
    }

    /**
     * Drafts the revaluation entry dated {@code asOf}: one line per foreign monetary account whose
     * value moved, and one line on {@code gainOrLoss} for the net gain or loss.
     *
     * @param gainOrLoss the base-currency account for exchange gains and losses, e.g. 90100
     * @return the draft entry, or empty if nothing moved
     * @throws IllegalStateException if a rate is missing
     */
    public static Optional<JournalEntry> draft(Ledger ledger, LocalDate asOf, ExchangeRates rates, Account gainOrLoss) {
        return draft(Objects.requireNonNull(ledger, "ledger").balances(), asOf, rates, gainOrLoss);
    }

    /** As {@link #draft(Ledger, LocalDate, ExchangeRates, Account)}, from balances alone, e.g. a balance store's. */
    public static Optional<JournalEntry> draft(Balances ledger, LocalDate asOf, ExchangeRates rates, Account gainOrLoss) {
        Objects.requireNonNull(ledger, "balances");
        Objects.requireNonNull(asOf, "asOf");
        Objects.requireNonNull(rates, "rates");
        Objects.requireNonNull(gainOrLoss, "gainOrLoss");
        ChartOfAccounts chart = ledger.chart();
        JournalEntry entry = JournalEntry.create(chart, asOf, "Foreign exchange revaluation as of " + asOf);

        boolean moved = false;
        for (Account account : chart.accounts()) {
            if (account.currency().equals(chart.baseCurrency()) || !MONETARY_TYPES.contains(account.type())) {
                continue;
            }
            BigDecimal foreign = ledger.foreignBalance(account.id(), asOf);
            BigDecimal carried = ledger.balance(account.id(), asOf);
            BigDecimal target = rates.require(account.currency(), chart.baseCurrency(), asOf).convert(foreign);
            BigDecimal difference = target.subtract(carried);
            if (difference.signum() == 0) {
                continue;
            }
            Side side = difference.signum() > 0 ? account.normalSide() : account.normalSide().opposite();
            entry.revalue(account, side, difference.abs());
            moved = true;
        }
        if (!moved) {
            return Optional.empty();
        }

        BigDecimal net = entry.totalDebits().subtract(entry.totalCredits());
        if (net.signum() > 0) {
            entry.credit(gainOrLoss, net);          // more value on the books: a gain
        } else if (net.signum() < 0) {
            entry.debit(gainOrLoss, net.negate());  // less value: a loss
        }
        return Optional.of(entry);
    }
}
