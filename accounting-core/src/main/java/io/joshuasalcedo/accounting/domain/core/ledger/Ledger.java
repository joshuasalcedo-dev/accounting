package io.joshuasalcedo.accounting.domain.core.ledger;

import io.joshuasalcedo.accounting.domain.core.report.ChangesInEquity;
import io.joshuasalcedo.accounting.domain.core.report.CashFlowStatement;
import io.joshuasalcedo.accounting.domain.core.money.ExchangeRate;
import io.joshuasalcedo.accounting.domain.core.TransactionId;
import io.joshuasalcedo.accounting.domain.core.account.Account;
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
 * Balances and the balance-based reports are worked out by {@link Balances}, from the postings'
 * daily totals, the same way they are from a balance store.
 */
public final class Ledger {

    private final ChartOfAccounts chart;
    private final List<LedgerPosting> postings;
    private final Balances balances;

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
                        line.side(), line.amount(), line.foreign(), entry.kind(), entry.reversalOf().orElse(null),
                        line.tags()));
            }
        }
        all.sort(Comparator.comparing(LedgerPosting::date));
        this.postings = List.copyOf(all);
        this.balances = Balances.of(chart, DailyTotal.of(this.postings));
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

    /** The postings added up per account and day: what a balance store keeps. */
    public List<DailyTotal> dailyTotals() {
        return DailyTotal.of(postings);
    }

    /** The postings added up per tag, account and day: what a balance store keeps per tag. */
    public List<TaggedTotal> taggedTotals() {
        return TaggedTotal.of(postings);
    }

    /** The balances of these postings, and every balance-based report. */
    public Balances balances() {
        return balances;
    }

    // ---- balances (see Balances)

    /** The account's balance at the end of {@code asOf}. */
    public BigDecimal balance(AccountId accountId, LocalDate asOf) {
        return balances.balance(accountId, asOf);
    }

    /** A foreign-currency account's balance in its own currency; see {@link Balances#foreignBalance}. */
    public BigDecimal foreignBalance(AccountId accountId, LocalDate asOf) {
        return balances.foreignBalance(accountId, asOf);
    }

    /** The average rate a foreign-currency account is carried at; see {@link Balances#carryingRate}. */
    public Optional<ExchangeRate> carryingRate(AccountId accountId, LocalDate asOf) {
        return balances.carryingRate(accountId, asOf);
    }

    /** The account's balance plus all its child accounts' balances, at the end of {@code asOf}. */
    public BigDecimal balanceWithChildren(AccountId accountId, LocalDate asOf) {
        return balances.balanceWithChildren(accountId, asOf);
    }

    /** How much the account's balance changed between {@code from} and {@code to}, both included. */
    public BigDecimal change(AccountId accountId, LocalDate from, LocalDate to) {
        return balances.change(accountId, from, to);
    }

    /** Every account with a non-zero balance at the end of {@code asOf}, in the base currency. */
    public List<AccountBalance> balances(LocalDate asOf) {
        return balances.balances(asOf);
    }

    /** Every account whose balance changed between {@code from} and {@code to}, in the base currency. */
    public List<AccountBalance> changes(LocalDate from, LocalDate to) {
        return balances.changes(from, to);
    }

    /** Cash and cash equivalents at the end of {@code asOf}, in the base currency. */
    public BigDecimal cash(LocalDate asOf) {
        return balances.cash(asOf);
    }

    // ---- reports

    public TrialBalance trialBalance(LocalDate asOf) {
        return balances.trialBalance(asOf);
    }

    /** See {@link Balances#incomeStatement}. */
    public IncomeStatement incomeStatement(LocalDate from, LocalDate to) {
        return balances.incomeStatement(from, to);
    }

    /** See {@link Balances#changesInEquity}. */
    public ChangesInEquity changesInEquity(LocalDate from, LocalDate to) {
        return balances.changesInEquity(from, to);
    }

    /** See {@link Balances#cashFlowStatement}. */
    public CashFlowStatement cashFlowStatement(LocalDate from, LocalDate to) {
        return balances.cashFlowStatement(from, to);
    }

    /** See {@link Balances#balanceSheet}. */
    public BalanceSheet balanceSheet(LocalDate asOf) {
        return balances.balanceSheet(asOf);
    }

    /** Every account that has an opening balance or postings in the period, in the base currency. */
    public GeneralLedger generalLedger(LocalDate from, LocalDate to) {
        return generalLedger(from, to, balances);
    }

    /**
     * The general ledger of this ledger's postings in the period, with each account's opening
     * balance taken from {@code openings}. Lets a ledger built from just the period's entries show
     * the right opening balances, e.g. taken from a balance store.
     */
    public GeneralLedger generalLedger(LocalDate from, LocalDate to, Balances openings) {
        List<GeneralLedger.AccountActivity> activity = new ArrayList<>();
        for (Account account : chart.accounts()) {
            BigDecimal opening = from.equals(LocalDate.MIN) ? BigDecimal.ZERO : openings.balance(account.id(), from.minusDays(1));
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
}
