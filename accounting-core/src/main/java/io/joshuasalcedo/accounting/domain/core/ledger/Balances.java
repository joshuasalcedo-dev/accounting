package io.joshuasalcedo.accounting.domain.core.ledger;

import io.joshuasalcedo.accounting.domain.Side;
import io.joshuasalcedo.accounting.domain.core.account.Account;
import io.joshuasalcedo.accounting.domain.core.account.AccountCategory;
import io.joshuasalcedo.accounting.domain.core.account.AccountId;
import io.joshuasalcedo.accounting.domain.core.account.AccountType;
import io.joshuasalcedo.accounting.domain.core.account.ChartOfAccounts;
import io.joshuasalcedo.accounting.domain.core.account.DetailType;
import io.joshuasalcedo.accounting.domain.core.money.ExchangeRate;
import io.joshuasalcedo.accounting.domain.core.money.ExchangeRates;
import io.joshuasalcedo.accounting.domain.core.money.FiatCurrency;
import io.joshuasalcedo.accounting.domain.core.report.AccountBalance;
import io.joshuasalcedo.accounting.domain.core.report.BalanceSheet;
import io.joshuasalcedo.accounting.domain.core.report.CashFlowStatement;
import io.joshuasalcedo.accounting.domain.core.report.ChangesInEquity;
import io.joshuasalcedo.accounting.domain.core.report.IncomeStatement;
import io.joshuasalcedo.accounting.domain.core.report.TrialBalance;

import java.math.BigDecimal;
import java.math.MathContext;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;

/**
 * Balances and the balance-based reports (trial balance, income statement, balance sheet, cash
 * flow, changes in equity), worked out from {@link DailyTotal}s alone. Built from a store of daily
 * totals, it never reads a journal entry, so it stays fast however many entries there are; a
 * {@link Ledger} uses it too, so both give the same answers.
 *
 * <p>Balances are on each account's normal side: positive means the account holds what it
 * normally holds. They are in the chart's base currency; {@link #foreignBalance} gives a
 * foreign-currency account's balance in its own currency.
 */
public final class Balances {

    private static final Set<DetailType> CAPITAL = Set.of(
            DetailType.OwnersEquity.OWNERS_EQUITY, DetailType.OwnersEquity.PARTNERS_EQUITY,
            DetailType.OwnersEquity.PARTNER_CONTRIBUTIONS, DetailType.OwnersEquity.PAID_IN_CAPITAL_OR_SURPLUS,
            DetailType.OwnersEquity.SHARE_CAPITAL, DetailType.OwnersEquity.ORDINARY_SHARES,
            DetailType.OwnersEquity.PREFERRED_SHARES);

    private static final Set<DetailType> DISTRIBUTION = Set.of(
            DetailType.OwnersEquity.PARTNER_DISTRIBUTIONS, DetailType.OwnersEquity.DIVIDEND_DISBURSED,
            DetailType.OwnersEquity.TREASURY_SHARES);

    private final ChartOfAccounts chart;
    private final Map<AccountId, List<DailyTotal>> byAccount = new HashMap<>();

    private Balances(ChartOfAccounts chart) {
        this.chart = Objects.requireNonNull(chart, "chart");
    }

    /**
     * Balances from {@code totals}, e.g. read from a balance store.
     *
     * @throws IllegalArgumentException if a total is for an account not in the chart
     */
    public static Balances of(ChartOfAccounts chart, Collection<DailyTotal> totals) {
        Balances balances = new Balances(chart);
        for (DailyTotal t : DailyTotal.combine(Objects.requireNonNull(totals, "totals"))) {
            if (chart.find(t.accountId()).isEmpty()) {
                throw new IllegalArgumentException("A total is for account " + t.accountId() + ", which is not in the chart");
            }
            balances.byAccount.computeIfAbsent(t.accountId(), k -> new ArrayList<>()).add(t);
        }
        return balances;
    }

    public ChartOfAccounts chart() {
        return chart;
    }

    /** Whether anything was ever posted to the account. */
    public boolean hasActivity(AccountId accountId) {
        return byAccount.containsKey(accountId);
    }

    // ---- balances

    /** The account's balance at the end of {@code asOf}. */
    public BigDecimal balance(AccountId accountId, LocalDate asOf) {
        Account account = require(accountId);
        return sum(account, totals(accountId, t -> !t.date().isAfter(asOf)), false);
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
        for (DailyTotal t : totals(accountId, t -> !t.date().isAfter(asOf))) {
            BigDecimal net = t.foreignDebit().subtract(t.foreignCredit());
            total = total.add(account.normalSide() == Side.DEBIT ? net : net.negate());
        }
        return total;
    }

    /**
     * The average rate a foreign-currency account is carried at: its base balance divided by its
     * foreign balance. Empty when the account is in the base currency or its foreign balance is zero.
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
        return sum(require(accountId), totals(accountId, t -> isBetween(t, from, to)), false);
    }

    /**
     * How much the account moved between {@code from} and {@code to} on its normal side, leaving
     * out year-end closing entries: what an income statement or a budget comparison counts.
     */
    public BigDecimal changeWithoutClosing(AccountId accountId, LocalDate from, LocalDate to) {
        return operatingChange(require(accountId), from, to);
    }

    /** Every account with a non-zero balance at the end of {@code asOf}. */
    public List<AccountBalance> balances(LocalDate asOf) {
        return chart.accounts().stream()
                .map(a -> new AccountBalance(a, balance(a.id(), asOf)))
                .filter(b -> b.amount().signum() != 0)
                .toList();
    }

    /** Every account whose balance changed between {@code from} and {@code to}. */
    public List<AccountBalance> changes(LocalDate from, LocalDate to) {
        return chart.accounts().stream()
                .map(a -> new AccountBalance(a, change(a.id(), from, to)))
                .filter(b -> b.amount().signum() != 0)
                .toList();
    }

    /** Cash and cash equivalents at the end of {@code asOf}, in the base currency. */
    public BigDecimal cash(LocalDate asOf) {
        return chart.accounts().stream()
                .filter(a -> a.type() == AccountType.CASH_AND_CASH_EQUIVALENTS)
                .map(a -> balance(a.id(), asOf))
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    // ---- reports

    public TrialBalance trialBalance(LocalDate asOf) {
        return new TrialBalance(asOf, chart.baseCurrency(), balances(asOf));
    }

    /**
     * Income and expenses between {@code from} and {@code to}. Year-end closing entries are left
     * out, so a closed year still shows its results.
     */
    public IncomeStatement incomeStatement(LocalDate from, LocalDate to) {
        return new IncomeStatement(from, to, chart.baseCurrency(), chart.accounts().stream()
                .filter(Balances::isIncomeStatement)
                .map(a -> new AccountBalance(a, operatingChange(a, from, to)))
                .filter(b -> b.amount().signum() != 0)
                .toList());
    }

    /**
     * The income statement translated into {@code currency}, e.g. books kept in USD shown in PHP. Income and
     * expenses are translated as they happened: each day's activity at that day's rate from {@code rates}. An
     * account kept in {@code currency} is not translated: its own amounts are used, exactly. Year-end closing
     * entries are left out, as in the statement in the base currency.
     *
     * @throws IllegalStateException if {@code rates} has no rate for a day with activity
     */
    public IncomeStatement incomeStatement(LocalDate from, LocalDate to, FiatCurrency currency, ExchangeRates rates) {
        Objects.requireNonNull(currency, "currency");
        Objects.requireNonNull(rates, "rates");
        if (currency.equals(chart.baseCurrency())) {
            return incomeStatement(from, to);
        }
        return new IncomeStatement(from, to, currency, chart.accounts().stream()
                .filter(Balances::isIncomeStatement)
                .map(a -> new AccountBalance(a, translatedChange(a, from, to, currency, rates)))
                .filter(b -> b.amount().signum() != 0)
                .toList());
    }

    /** An account's change in the period in {@code currency}, on its normal side, without closing entries. */
    private BigDecimal translatedChange(Account account, LocalDate from, LocalDate to, FiatCurrency currency,
                                       ExchangeRates rates) {
        BigDecimal total = BigDecimal.ZERO;
        for (DailyTotal t : totals(account.id(), t -> isBetween(t, from, to))) {
            BigDecimal net = t.debit().subtract(t.closingDebit()).subtract(t.credit().subtract(t.closingCredit()));
            if (net.signum() == 0) {
                continue;
            }
            BigDecimal day;
            if (account.currency().equals(currency)) {
                // its own amounts; a closing entry on the same day is left out in proportion
                BigDecimal foreign = t.foreignDebit().subtract(t.foreignCredit());
                BigDecimal all = t.debit().subtract(t.credit());
                day = all.compareTo(net) == 0 ? foreign
                        : foreign.multiply(net).divide(all, currency.decimalPlaces(), java.math.RoundingMode.HALF_EVEN);
            } else {
                day = rate(rates, t.date(), currency).convert(net);
            }
            total = total.add(account.normalSide() == Side.DEBIT ? day : day.negate());
        }
        return total;
    }

    /** The base currency's rate into {@code currency} on {@code date}, or the inverse of the rate the other way. */
    private ExchangeRate rate(ExchangeRates rates, LocalDate date, FiatCurrency currency) {
        return rates.find(chart.baseCurrency(), currency, date)
                .or(() -> rates.find(currency, chart.baseCurrency(), date).map(r -> new ExchangeRate(
                        chart.baseCurrency(), currency, BigDecimal.ONE.divide(r.rate(), MathContext.DECIMAL64), date)))
                .orElseThrow(() -> new IllegalStateException("No exchange rate from " + chart.baseCurrency().code()
                        + " to " + currency.code() + " for " + date + ", needed to show the income statement in "
                        + currency.code()));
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

    /**
     * How equity moved between {@code from} and {@code to}: the period's net income, what owners
     * put in and took out, and anything else booked straight to equity. Opening and closing equity
     * include earnings not yet closed, so they match the balance sheet's total equity.
     *
     * <p>Capital accounts (owner's, partner's or share capital, contributions) count their credits
     * as contributions and their debits as distributions. Distribution accounts (drawings,
     * dividends, treasury shares) count their debits as distributions. Everything else, such as
     * opening balance equity or a direct retained-earnings adjustment, is "other". Year-end closing
     * entries only move earnings within equity, so they are left out.
     */
    public ChangesInEquity changesInEquity(LocalDate from, LocalDate to) {
        BigDecimal contributions = BigDecimal.ZERO;
        BigDecimal distributions = BigDecimal.ZERO;
        BigDecimal other = BigDecimal.ZERO;
        for (Account account : chart.accounts()) {
            if (account.category() != AccountCategory.EQUITY) {
                continue;
            }
            for (DailyTotal t : totals(account.id(), t -> isBetween(t, from, to))) {
                BigDecimal debits = t.debit().subtract(t.closingDebit());
                BigDecimal credits = t.credit().subtract(t.closingCredit());
                if (CAPITAL.contains(account.detailType())) {
                    contributions = contributions.add(credits);
                    distributions = distributions.add(debits);
                } else if (DISTRIBUTION.contains(account.detailType())) {
                    distributions = distributions.add(debits);
                    other = other.add(credits);
                } else {
                    other = other.add(credits).subtract(debits);
                }
            }
        }
        BigDecimal opening = from.equals(LocalDate.MIN) ? BigDecimal.ZERO : balanceSheet(from.minusDays(1)).totalEquity();
        return new ChangesInEquity(from, to, chart.baseCurrency(), opening, incomeStatement(from, to).netIncome(),
                contributions, distributions, other);
    }

    /**
     * Where cash came from and went between {@code from} and {@code to}, by the indirect method:
     * net income, adjusted for every other balance that moved. Cash is the cash and cash
     * equivalents accounts (bank, e-wallet, cash on hand); crypto is not cash.
     *
     * <ul>
     *   <li>Operating: net income, accumulated depreciation and amortisation added back, and the
     *       changes in receivables, other current assets, payables, credit cards and other current
     *       liabilities.</li>
     *   <li>Investing: fixed and other non-current assets, crypto included.</li>
     *   <li>Financing: loans, long-term debt and owners' equity.</li>
     *   <li>The revaluation of foreign-currency cash shows on its own line, not as operating cash.</li>
     * </ul>
     * Opening cash plus every line equals closing cash, because every entry balances.
     */
    public CashFlowStatement cashFlowStatement(LocalDate from, LocalDate to) {
        BigDecimal exchangeOnCash = BigDecimal.ZERO;
        for (Account account : chart.accounts()) {
            if (account.type() == AccountType.CASH_AND_CASH_EQUIVALENTS) {
                for (DailyTotal t : totals(account.id(), t -> isBetween(t, from, to))) {
                    exchangeOnCash = exchangeOnCash.add(t.revaluationDebit()).subtract(t.revaluationCredit());
                }
            }
        }
        List<CashFlowStatement.Item> items = new ArrayList<>();
        items.add(new CashFlowStatement.Item(CashFlowStatement.Activity.OPERATING, "Net income",
                incomeStatement(from, to).netIncome()));
        if (exchangeOnCash.signum() != 0) {
            items.add(new CashFlowStatement.Item(CashFlowStatement.Activity.OPERATING,
                    "Unrealised exchange difference on cash", exchangeOnCash.negate()));
        }
        for (Account account : chart.accounts()) {
            if (isIncomeStatement(account) || account.type() == AccountType.CASH_AND_CASH_EQUIVALENTS) {
                continue;
            }
            BigDecimal change = operatingChange(account, from, to);
            if (change.signum() == 0) {
                continue;
            }
            // More of a credit-side balance (a liability, equity, accumulated depreciation) is cash in;
            // more of a debit-side balance (a receivable, equipment) is cash out.
            BigDecimal cashEffect = account.normalSide() == Side.CREDIT ? change : change.negate();
            items.add(new CashFlowStatement.Item(activityOf(account), label(account, change), cashEffect));
        }
        if (exchangeOnCash.signum() != 0) {
            items.add(new CashFlowStatement.Item(CashFlowStatement.Activity.EXCHANGE_DIFFERENCES,
                    "Effect of exchange rate changes on cash", exchangeOnCash));
        }
        BigDecimal openingCash = from.equals(LocalDate.MIN) ? BigDecimal.ZERO : cash(from.minusDays(1));
        return new CashFlowStatement(from, to, chart.baseCurrency(), openingCash, items);
    }

    // ---- helpers

    private List<DailyTotal> totals(AccountId accountId, Predicate<DailyTotal> test) {
        return byAccount.getOrDefault(accountId, List.of()).stream().filter(test).toList();
    }

    private Account require(AccountId accountId) {
        return chart.find(accountId)
                .orElseThrow(() -> new IllegalArgumentException("Account " + accountId + " is not in the chart"));
    }

    /** On the account's normal side: up on its normal side, down on the other. */
    private static BigDecimal sum(Account account, List<DailyTotal> totals, boolean withoutClosing) {
        BigDecimal total = BigDecimal.ZERO;
        for (DailyTotal t : totals) {
            BigDecimal debits = withoutClosing ? t.debit().subtract(t.closingDebit()) : t.debit();
            BigDecimal credits = withoutClosing ? t.credit().subtract(t.closingCredit()) : t.credit();
            BigDecimal net = debits.subtract(credits);
            total = total.add(account.normalSide() == Side.DEBIT ? net : net.negate());
        }
        return total;
    }

    /** The change on the account's normal side, leaving out year-end closing entries. */
    private BigDecimal operatingChange(Account account, LocalDate from, LocalDate to) {
        return sum(account, totals(account.id(), t -> isBetween(t, from, to)), true);
    }

    private static boolean isBetween(DailyTotal t, LocalDate from, LocalDate to) {
        return !t.date().isBefore(from) && !t.date().isAfter(to);
    }

    private static CashFlowStatement.Activity activityOf(Account account) {
        return switch (account.type()) {
            case FIXED_ASSETS, NON_CURRENT_ASSETS -> account.detailType().contra()
                    ? CashFlowStatement.Activity.OPERATING   // accumulated depreciation: a non-cash expense added back
                    : CashFlowStatement.Activity.INVESTING;
            case NON_CURRENT_LIABILITIES, OWNERS_EQUITY -> CashFlowStatement.Activity.FINANCING;
            case CURRENT_LIABILITIES -> account.detailType() == DetailType.CurrentLiabilities.LOAN_PAYABLE
                    ? CashFlowStatement.Activity.FINANCING
                    : CashFlowStatement.Activity.OPERATING;
            default -> CashFlowStatement.Activity.OPERATING;
        };
    }

    private static String label(Account account, BigDecimal change) {
        if (account.detailType().contra() && account.category() == AccountCategory.ASSET) {
            return account.name() + " (added back)";
        }
        return (change.signum() > 0 ? "Increase in " : "Decrease in ") + account.name();
    }

    private static boolean isIncomeStatement(Account account) {
        return account.category() == AccountCategory.REVENUE || account.category() == AccountCategory.EXPENSE;
    }
}
