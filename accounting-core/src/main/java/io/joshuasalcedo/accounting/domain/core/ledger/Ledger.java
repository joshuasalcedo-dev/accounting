package io.joshuasalcedo.accounting.domain.core.ledger;

import io.joshuasalcedo.accounting.domain.core.money.ExchangeRate;
import io.joshuasalcedo.accounting.domain.core.money.FiatCurrency;
import io.joshuasalcedo.accounting.domain.core.TransactionId;
import io.joshuasalcedo.accounting.domain.core.account.Account;
import io.joshuasalcedo.accounting.domain.core.account.AccountCategory;
import io.joshuasalcedo.accounting.domain.core.account.AccountId;
import io.joshuasalcedo.accounting.domain.core.account.ChartOfAccounts;
import io.joshuasalcedo.accounting.domain.core.journal.JournalEntry;
import io.joshuasalcedo.accounting.domain.core.journal.JournalLine;
import io.joshuasalcedo.accounting.domain.core.report.AccountBalance;
import io.joshuasalcedo.accounting.domain.core.report.BalanceSheet;
import io.joshuasalcedo.accounting.domain.core.report.GeneralLedger;
import io.joshuasalcedo.accounting.domain.core.report.IncomeStatement;
import io.joshuasalcedo.accounting.domain.core.report.TrialBalance;

import java.math.BigDecimal;
import java.math.MathContext;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Predicate;

/**
 * The journal regrouped by account: everything posted to each account, its balances, and the
 * standard reports built from them.
 *
 * <p>It keeps no data of its own. Build one from a chart and its posted journal entries (from
 * the application's {@code JournalEntryRepository.findPosted}); the journal stays the only record.
 *
 * <p>Balances are on each account's normal side: positive means the account holds what it
 * normally holds. They are in the chart's base currency; {@link #foreignBalance} gives a
 * foreign-currency account's balance in its own currency. Reports are always in the base currency.
 */
public final class Ledger {

    private final ChartOfAccounts chart;
    private final List<LedgerPosting> postings;

    /**
     * @throws IllegalArgumentException if an entry is given twice, is not posted, belongs to another chart, is in
     *                                  another base currency, or a line is on an account not in
     *                                  {@code chart}
     */
    public Ledger(ChartOfAccounts chart, Collection<JournalEntry> postedEntries) {
        this.chart = Objects.requireNonNull(chart, "chart");
        List<LedgerPosting> all = new ArrayList<>();
        java.util.Set<JournalEntry> seen = new java.util.HashSet<>();
        for (JournalEntry entry : Objects.requireNonNull(postedEntries, "postedEntries")) {
            if (!seen.add(entry)) {
                throw new IllegalArgumentException("Journal entry " + entry.id().value()
                        + " was given twice; it would be counted twice");
            }
            if (!entry.affectsLedger()) {
                throw new IllegalArgumentException("Journal entry " + entry.id().value() + " is not posted");
            }
            if (!entry.chartId().equals(chart.id())) {
                throw new IllegalArgumentException("Journal entry " + entry.id().value()
                        + " belongs to another set of books (chart " + entry.chartId().value() + ")");
            }
            if (!entry.currency().equals(chart.baseCurrency())) {
                throw new IllegalArgumentException("Journal entry " + entry.id().value() + " is in "
                        + entry.currency().code() + " but the books are in " + chart.baseCurrency().code());
            }
            for (JournalLine line : entry.lines()) {
                if (chart.find(line.accountId()).isEmpty()) {
                    throw new IllegalArgumentException("Journal entry " + entry.id().value()
                            + " posts to account " + line.accountId() + ", which is not in the chart");
                }
                all.add(new LedgerPosting(line.accountId(), entry.date(), entry.id(),
                        entry.transactionId().orElse(null), entry.referenceId().orElse(null), entry.description(),
                        line.side(), line.amount(), line.foreign()));
            }
        }
        all.sort(Comparator.comparing(LedgerPosting::date));
        this.postings = List.copyOf(all);
    }

    public ChartOfAccounts chart() {
        return chart;
    }

    // ---- postings

    /** Every posting to the account, in date order. */
    public List<LedgerPosting> postings(AccountId accountId) {
        return filter(p -> p.accountId().equals(accountId));
    }

    /** The postings to the account between {@code from} and {@code to}, both included. */
    public List<LedgerPosting> postings(AccountId accountId, LocalDate from, LocalDate to) {
        return filter(p -> p.accountId().equals(accountId) && p.isBetween(from, to));
    }

    /** Every posting from entries with this reference id, across all accounts. */
    public List<LedgerPosting> postings(String referenceId) {
        return filter(p -> referenceId.equals(p.referenceId()));
    }

    /**
     * Whether anything was ever posted to the account. Use it to decide whether an account may be
     * removed, e.g. {@code chart.remove(id, (chartId, accountId) -> !ledger.hasPostings(accountId))}.
     */
    public boolean hasPostings(AccountId accountId) {
        return postings.stream().anyMatch(p -> p.accountId().equals(accountId));
    }

    /** Every posting made by one transaction, across all accounts. */
    public List<LedgerPosting> postings(TransactionId transactionId) {
        return filter(p -> transactionId.equals(p.transactionId()));
    }

    // ---- balances

    /** The account's balance at the end of {@code asOf}. */
    public BigDecimal balance(AccountId accountId, LocalDate asOf) {
        Account account = require(accountId);
        return sum(account, filter(p -> p.accountId().equals(accountId) && !p.date().isAfter(asOf)));
    }

    /**
     * A foreign-currency account's balance in its own currency at the end of {@code asOf}, e.g.
     * 1,000.00 USD. For a base-currency account it is the same as {@link #balance}.
     */
    public BigDecimal foreignBalance(AccountId accountId, LocalDate asOf) {
        Account account = require(accountId);
        if (account.currency().equals(chart.baseCurrency())) {
            return balance(accountId, asOf);
        }
        BigDecimal total = BigDecimal.ZERO;
        for (LedgerPosting p : filter(p -> p.accountId().equals(accountId) && !p.date().isAfter(asOf))) {
            BigDecimal amount = p.foreignAmount().map(f -> f.amount()).orElse(BigDecimal.ZERO);
            total = p.side() == account.normalSide() ? total.add(amount) : total.subtract(amount);
        }
        return total;
    }

    /**
     * The average rate a foreign-currency account is carried at: its base balance divided by its
     * foreign balance. Use it to take money out at what it cost, e.g. when converting dollars to
     * pesos; the difference from the day's rate is the exchange gain or loss. Empty when the
     * account is in the base currency or its foreign balance is zero.
     */
    public Optional<ExchangeRate> carryingRate(AccountId accountId, LocalDate asOf) {
        Account account = require(accountId);
        BigDecimal foreign = foreignBalance(accountId, asOf);
        if (account.currency().equals(chart.baseCurrency()) || foreign.signum() == 0) {
            return Optional.empty();
        }
        BigDecimal rate = balance(accountId, asOf).divide(foreign, MathContext.DECIMAL64);
        if (rate.signum() <= 0) {
            return Optional.empty();
        }
        return Optional.of(new ExchangeRate(account.currency(), chart.baseCurrency(), rate, asOf));
    }

    /** The account's balance plus all its child accounts' balances, at the end of {@code asOf}. */
    public BigDecimal balanceWithChildren(AccountId accountId, LocalDate asOf) {
        BigDecimal total = balance(accountId, asOf);
        for (Account child : chart.children(accountId)) {
            total = total.add(balanceWithChildren(child.id(), asOf));
        }
        return total;
    }

    /** How much the account's balance changed between {@code from} and {@code to}, both included. */
    public BigDecimal change(AccountId accountId, LocalDate from, LocalDate to) {
        return sum(require(accountId), postings(accountId, from, to));
    }

    /** Every account with a non-zero balance at the end of {@code asOf}, in the base currency. */
    public List<AccountBalance> balances(LocalDate asOf) {
        return chart.accounts().stream()
                .map(a -> new AccountBalance(a, balance(a.id(), asOf)))
                .filter(b -> b.amount().signum() != 0)
                .toList();
    }

    /** Every account whose balance changed between {@code from} and {@code to}, in the base currency. */
    public List<AccountBalance> changes(LocalDate from, LocalDate to) {
        return chart.accounts().stream()
                .map(a -> new AccountBalance(a, change(a.id(), from, to)))
                .filter(b -> b.amount().signum() != 0)
                .toList();
    }

    // ---- reports

    public TrialBalance trialBalance(LocalDate asOf) {
        return new TrialBalance(asOf, chart.baseCurrency(), balances(asOf));
    }

    public IncomeStatement incomeStatement(LocalDate from, LocalDate to) {
        return new IncomeStatement(from, to, chart.baseCurrency(), changes(from, to).stream()
                .filter(b -> isIncomeStatement(b.account()))
                .toList());
    }

    /**
     * The balance sheet at the end of {@code asOf}. Current earnings are the revenue and expense
     * balances not yet closed into equity, so it balances before and after year-end closing.
     */
    public BalanceSheet balanceSheet(LocalDate asOf) {
        FiatCurrency currency = chart.baseCurrency();
        List<AccountBalance> all = balances(asOf);
        BigDecimal currentEarnings = new IncomeStatement(LocalDate.MIN, asOf, currency,
                all.stream().filter(b -> isIncomeStatement(b.account())).toList()).netIncome();
        return new BalanceSheet(asOf, currency,
                all.stream().filter(b -> !isIncomeStatement(b.account())).toList(), currentEarnings);
    }

    /** Every account that has an opening balance or postings in the period, in the base currency. */
    public GeneralLedger generalLedger(LocalDate from, LocalDate to) {
        List<GeneralLedger.AccountActivity> activity = new ArrayList<>();
        for (Account account : chart.accounts()) {
            BigDecimal opening = from.equals(LocalDate.MIN) ? BigDecimal.ZERO : balance(account.id(), from.minusDays(1));
            List<GeneralLedger.Posting> inPeriod = postings(account.id(), from, to).stream()
                    .map(p -> new GeneralLedger.Posting(p.date(), p.entryId(), p.description(), p.side(), p.amount()))
                    .toList();
            if (opening.signum() != 0 || !inPeriod.isEmpty()) {
                activity.add(new GeneralLedger.AccountActivity(account, opening, inPeriod));
            }
        }
        return new GeneralLedger(from, to, chart.baseCurrency(), activity);
    }

    // ---- helpers

    private List<LedgerPosting> filter(Predicate<LedgerPosting> test) {
        return postings.stream().filter(test).toList();
    }

    private Account require(AccountId accountId) {
        return chart.find(accountId)
                .orElseThrow(() -> new IllegalArgumentException("Account " + accountId + " is not in the chart"));
    }

    /** The sum of postings on the account's normal side: up on its normal side, down on the other. */
    private static BigDecimal sum(Account account, List<LedgerPosting> postings) {
        BigDecimal total = BigDecimal.ZERO;
        for (LedgerPosting p : postings) {
            total = p.side() == account.normalSide() ? total.add(p.amount()) : total.subtract(p.amount());
        }
        return total;
    }

    private static boolean isIncomeStatement(Account account) {
        return account.category() == AccountCategory.REVENUE || account.category() == AccountCategory.EXPENSE;
    }
}
