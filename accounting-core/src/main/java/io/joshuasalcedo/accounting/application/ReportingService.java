package io.joshuasalcedo.accounting.application;

import io.joshuasalcedo.accounting.application.dto.Budget;
import java.util.LinkedHashMap;
import io.joshuasalcedo.accounting.domain.core.ledger.TaggedTotal;
import io.joshuasalcedo.accounting.domain.core.Tag;
import io.joshuasalcedo.accounting.domain.bank.rule.ImportRuleId;
import io.joshuasalcedo.accounting.application.dto.Industry;
import io.joshuasalcedo.accounting.application.dto.BalanceCheck;
import io.joshuasalcedo.accounting.application.dto.ReviewItem;
import io.joshuasalcedo.accounting.domain.bank.entity.BankAccount;
import io.joshuasalcedo.accounting.domain.bank.entity.BankAccountId;
import io.joshuasalcedo.accounting.domain.bank.entity.BankTransaction;
import io.joshuasalcedo.accounting.domain.bank.entity.BankTransactionId;
import io.joshuasalcedo.accounting.domain.bank.reconciliation.Reconciliation;
import io.joshuasalcedo.accounting.domain.bank.reconciliation.ReconciliationId;
import io.joshuasalcedo.accounting.domain.bank.reconciliation.ReconciliationItem;
import io.joshuasalcedo.accounting.domain.bank.rule.CounterAccounts;
import io.joshuasalcedo.accounting.domain.bank.rule.ImportRule;
import io.joshuasalcedo.accounting.domain.bank.service.ImportRuleEngine;
import io.joshuasalcedo.accounting.domain.bank.service.ReconciliationService;
import io.joshuasalcedo.accounting.domain.core.account.Account;
import io.joshuasalcedo.accounting.domain.core.account.AccountId;
import io.joshuasalcedo.accounting.domain.core.account.ChartOfAccounts;
import io.joshuasalcedo.accounting.domain.core.account.ChartOfAccountsId;
import io.joshuasalcedo.accounting.domain.core.journal.JournalEntry;
import io.joshuasalcedo.accounting.domain.core.journal.JournalEntryId;
import io.joshuasalcedo.accounting.domain.core.ledger.Balances;
import io.joshuasalcedo.accounting.domain.core.ledger.DailyTotal;
import io.joshuasalcedo.accounting.domain.core.ledger.Ledger;
import io.joshuasalcedo.accounting.domain.core.report.BalanceSheet;
import io.joshuasalcedo.accounting.domain.core.report.CashFlowStatement;
import io.joshuasalcedo.accounting.domain.core.report.ChangesInEquity;
import io.joshuasalcedo.accounting.domain.core.report.GeneralLedger;
import io.joshuasalcedo.accounting.domain.core.report.IncomeStatement;
import io.joshuasalcedo.accounting.domain.core.report.TrialBalance;

import java.lang.System.Logger;
import java.lang.System.Logger.Level;
import io.joshuasalcedo.accounting.domain.core.money.FiatCurrency;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Map;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * The one entry point for reading the books. It changes nothing and publishes nothing.
 *
 * <p>It does not render reports. It works out their values and returns them as models (a
 * {@link TrialBalance}, an {@link IncomeStatement}, ...), each with its totals and a
 * {@code lines()} list in display order; turning them into a page, a PDF or a spreadsheet is up
 * to whoever calls it. It also gives the read-only lists the screens need: the review queue, the
 * accounts a transaction can go to, reconciliation candidates.
 *
 * <p>Every amount in a report is in the books' base currency. Balance-based reports read the
 * balance store's daily totals, never every entry, so they stay fast as the books grow; the
 * general ledger reads only its period's entries.
 *
 * <p>It logs through {@link System.Logger} (logger {@code io.joshuasalcedo.accounting}) at DEBUG:
 * what was asked for and how long it took.
 */
public class ReportingService {

    private static final Logger LOG = System.getLogger("io.joshuasalcedo.accounting");

    private final AccountingPorts ports;
    private final ImportRuleEngine ruleEngine = new ImportRuleEngine();
    private final ReconciliationService reconciliationService = new ReconciliationService();

    public ReportingService(AccountingPorts ports) {
        this.ports = Objects.requireNonNull(ports, "ports");
    }

    // ==== the books

    public ChartOfAccounts chartOfAccounts(ChartOfAccountsId chartId) {
        return read("chart of accounts", () -> chart(chartId));
    }

    public Optional<JournalEntry> journalEntry(JournalEntryId entryId) {
        return read("journal entry", () -> ports.entries().findById(entryId));
    }

    /** An account's balance at the end of {@code asOf}, in the base currency. */
    public BigDecimal balance(ChartOfAccountsId chartId, AccountId accountId, LocalDate asOf) {
        return read("balance", () -> balancesUpTo(chartId, asOf).balance(accountId, asOf));
    }

    /** An account's balance in its own currency, for an account kept in another currency. */
    public BigDecimal foreignBalance(ChartOfAccountsId chartId, AccountId accountId, LocalDate asOf) {
        return read("foreign balance", () -> balancesUpTo(chartId, asOf).foreignBalance(accountId, asOf));
    }

    /** The industries a business can start from, for a set-up screen. */
    public List<Industry> industries() {
        return read("industries", () -> ports.templates().industries());
    }

    /** The account's balance plus all its child accounts' balances, e.g. Sales with its sub-accounts. */
    public BigDecimal balanceWithChildren(ChartOfAccountsId chartId, AccountId accountId, LocalDate asOf) {
        return read("balance with children", () -> balancesUpTo(chartId, asOf).balanceWithChildren(accountId, asOf));
    }

    /** The journal: every entry on the books dated in the period, posted or voided, oldest first. */
    public List<JournalEntry> journal(ChartOfAccountsId chartId, LocalDate from, LocalDate to) {
        return read("journal", () -> ports.entries().findPosted(chartId, from, to));
    }

    /** Every entry with this outside reference, e.g. all entries for invoice "INV-0001". */
    public List<JournalEntry> entriesByReference(ChartOfAccountsId chartId, String reference) {
        return read("entries by reference", () -> ports.entries().findByReferenceId(chartId, reference));
    }

    // ==== financial statements

    public TrialBalance trialBalance(ChartOfAccountsId chartId, LocalDate asOf) {
        return read("trial balance", () -> balancesUpTo(chartId, asOf).trialBalance(asOf));
    }

    public IncomeStatement incomeStatement(ChartOfAccountsId chartId, LocalDate from, LocalDate to) {
        return read("income statement", () -> balancesUpTo(chartId, to).incomeStatement(from, to));
    }

    /**
     * The income statement shown in another currency, e.g. books kept in USD shown in PHP: each day's income and
     * expenses at that day's rate; accounts kept in {@code currency} keep their own amounts.
     *
     * @throws IllegalStateException if there is no exchange rate for a day with activity
     */
    public IncomeStatement incomeStatement(ChartOfAccountsId chartId, LocalDate from, LocalDate to, FiatCurrency currency) {
        return read("income statement in " + currency.code(),
                () -> balancesUpTo(chartId, to).incomeStatement(from, to, currency, ports.rates()));
    }

    public BalanceSheet balanceSheet(ChartOfAccountsId chartId, LocalDate asOf) {
        return read("balance sheet", () -> balancesUpTo(chartId, asOf).balanceSheet(asOf));
    }

    public CashFlowStatement cashFlowStatement(ChartOfAccountsId chartId, LocalDate from, LocalDate to) {
        return read("cash flow statement", () -> balancesUpTo(chartId, to).cashFlowStatement(from, to));
    }

    public ChangesInEquity changesInEquity(ChartOfAccountsId chartId, LocalDate from, LocalDate to) {
        return read("changes in equity", () -> balancesUpTo(chartId, to).changesInEquity(from, to));
    }

    /** Every account's opening balance and postings in the period. */
    public GeneralLedger generalLedger(ChartOfAccountsId chartId, LocalDate from, LocalDate to) {
        return read("general ledger", () -> periodLedger(chartId, from, to));
    }

    /** One account's opening balance and postings in the period, e.g. a bank account's register. */
    public Optional<GeneralLedger.AccountActivity> accountActivity(ChartOfAccountsId chartId, AccountId accountId,
                                                                   LocalDate from, LocalDate to) {
        return read("account activity", () -> periodLedger(chartId, from, to).accounts().stream()
                .filter(a -> a.account().id().equals(accountId))
                .findFirst());
    }

    /**
     * Each budgeted account's planned amount against what happened between {@code from} and
     * {@code to}, on its normal side, without year-end closing entries. {@code variance} is actual
     * minus budget: for income, positive is better than planned; for expenses, worse.
     */
    public List<Budget.Line> budgetComparison(ChartOfAccountsId chartId, LocalDate from, LocalDate to, Budget budget) {
        Objects.requireNonNull(budget, "budget");
        return read("budget comparison", () -> {
            Balances balances = balancesUpTo(chartId, to);
            return budget.amounts().entrySet().stream()
                    .sorted(Map.Entry.comparingByKey(Comparator.comparing(AccountId::value)))
                    .map(e -> {
                        String name = balances.chart().find(e.getKey()).map(Account::name).orElseThrow(() ->
                                new IllegalArgumentException("Budgeted account " + e.getKey() + " is not in the chart"));
                        BigDecimal actual = balances.changeWithoutClosing(e.getKey(), from, to);
                        return new Budget.Line(e.getKey(), name, e.getValue(), actual, actual.subtract(e.getValue()));
                    })
                    .toList();
        });
    }

    // ==== by tag

    /** Every value the books use for a tag key, e.g. every principal, sorted. */
    public List<String> tagValues(ChartOfAccountsId chartId, String key) {
        return read("tag values", () -> ports.balances().taggedTotalsUpTo(chartId, key, null, LocalDate.MAX).stream()
                .map(t -> t.tag().value()).distinct().sorted().toList());
    }

    /**
     * An account's balance per value of a tag key at the end of {@code asOf}, e.g. Due to
     * principals per {@code principal}. Untagged postings are not in it, so the values need not add
     * up to the account's balance.
     */
    public Map<String, BigDecimal> balancesByTag(ChartOfAccountsId chartId, AccountId accountId, String key, LocalDate asOf) {
        return read("balances by tag", () -> {
            ChartOfAccounts chart = chart(chartId);
            Map<String, List<DailyTotal>> byValue = new java.util.TreeMap<>();
            ports.balances().taggedTotalsUpTo(chartId, key, null, asOf).stream()
                    .filter(t -> t.total().accountId().equals(accountId))
                    .forEach(t -> byValue.computeIfAbsent(t.tag().value(), v -> new ArrayList<>()).add(t.total()));
            Map<String, BigDecimal> balances = new LinkedHashMap<>();
            byValue.forEach((value, totals) -> balances.put(value, Balances.of(chart, totals).balance(accountId, asOf)));
            return balances;
        });
    }

    /** An account's balance at the end of {@code asOf}, counting only the lines tagged {@code tag}. */
    public BigDecimal balance(ChartOfAccountsId chartId, AccountId accountId, LocalDate asOf, Tag tag) {
        return read("balance for tag", () -> tagged(chartId, tag, asOf).balance(accountId, asOf));
    }

    /** The income statement of only the lines tagged {@code tag}, e.g. the profit made for one principal. */
    public IncomeStatement incomeStatement(ChartOfAccountsId chartId, LocalDate from, LocalDate to, Tag tag) {
        return read("income statement for tag", () -> tagged(chartId, tag, to).incomeStatement(from, to));
    }

    /** The income statement of only the lines tagged {@code tag}, shown in {@code currency}. */
    public IncomeStatement incomeStatement(ChartOfAccountsId chartId, LocalDate from, LocalDate to, Tag tag,
                                           FiatCurrency currency) {
        return read("income statement for tag in " + currency.code(),
                () -> tagged(chartId, tag, to).incomeStatement(from, to, currency, ports.rates()));
    }

    /** The trial balance of only the lines tagged {@code tag}. */
    public TrialBalance trialBalance(ChartOfAccountsId chartId, LocalDate asOf, Tag tag) {
        return read("trial balance for tag", () -> tagged(chartId, tag, asOf).trialBalance(asOf));
    }

    private Balances tagged(ChartOfAccountsId chartId, Tag tag, LocalDate upTo) {
        return Balances.of(chart(chartId), ports.balances().taggedTotalsUpTo(chartId, tag.key(), tag.value(), upTo)
                .stream().map(TaggedTotal::total).toList());
    }

    // ==== bank accounts and review

    public List<BankAccount> bankAccounts(ChartOfAccountsId chartId) {
        return read("bank accounts", () -> ports.bankAccounts().findByChart(chartId));
    }

    public Optional<BankAccount> bankAccount(BankAccountId bankAccountId) {
        return read("bank account", () -> ports.bankAccounts().findById(bankAccountId));
    }

    public Optional<BankTransaction> bankTransaction(BankTransactionId transactionId) {
        return read("bank transaction", () -> ports.bankTransactions().findById(transactionId));
    }

    public Optional<ImportRule> rule(ImportRuleId ruleId) {
        return read("import rule", () -> ports.rules().findById(ruleId));
    }

    public Optional<Reconciliation> reconciliation(ReconciliationId reconciliationId) {
        return read("reconciliation", () -> ports.reconciliations().findById(reconciliationId));
    }

    /** Every enabled rule that matches the transaction, the one that would win first: for showing why. */
    public List<ImportRule> matchingRules(BankTransactionId transactionId) {
        return read("matching rules", () -> {
            BankTransaction transaction = ports.bankTransactions().findById(transactionId)
                    .orElseThrow(() -> new IllegalArgumentException("Bank transaction " + transactionId.value() + " not found"));
            BankAccount bankAccount = requireBankAccount(transaction.bankAccountId());
            List<ImportRule> enabled = ports.rules().findByChart(bankAccount.chartId()).stream()
                    .filter(ImportRule::isEnabled).toList();
            return ruleEngine.matchingRules(transaction, enabled);
        });
    }

    /** The bank account's transactions dated in the period, whatever their status. */
    public List<BankTransaction> bankTransactions(BankAccountId bankAccountId, LocalDate from, LocalDate to) {
        return read("bank transactions", () -> ports.bankTransactions().findByBankAccount(bankAccountId, from, to));
    }

    /**
     * The transactions waiting for review, oldest first, each with what the enabled rules suggest.
     * Nothing is added; that is {@code AccountingService.autoReview} or a person's choice.
     */
    public List<ReviewItem> reviewQueue(BankAccountId bankAccountId) {
        return read("review queue", () -> {
            BankAccount bankAccount = requireBankAccount(bankAccountId);
            List<ImportRule> rules = rules(bankAccount.chartId()).stream().filter(ImportRule::isEnabled).toList();
            return ports.bankTransactions().findForReview(bankAccountId).stream()
                    .sorted(Comparator.comparing(BankTransaction::date))
                    .map(t -> new ReviewItem(t, ruleEngine.suggest(t, rules)))
                    .toList();
        });
    }

    /**
     * The accounts a transaction can be added to, most likely first: for money out, expenses
     * first; for money in, income first. The bank's own account is left out.
     */
    public List<Account> availableAccounts(BankTransactionId transactionId) {
        return read("available accounts", () -> {
            BankTransaction transaction = ports.bankTransactions().findById(transactionId)
                    .orElseThrow(() -> new IllegalArgumentException("Bank transaction " + transactionId.value() + " not found"));
            BankAccount bankAccount = requireBankAccount(transaction.bankAccountId());
            return CounterAccounts.forTransaction(chart(bankAccount.chartId()), bankAccount, transaction);
        });
    }

    /** The import rules of the books in the order they run: lowest priority number first, then by name. */
    public List<ImportRule> rules(ChartOfAccountsId chartId) {
        return read("import rules", () -> ports.rules().findByChart(chartId).stream()
                .sorted(Comparator.comparingInt(ImportRule::priority).thenComparing(ImportRule::name))
                .toList());
    }

    // ==== reconciliation

    public List<Reconciliation> reconciliations(BankAccountId bankAccountId) {
        return read("reconciliations", () -> ports.reconciliations().findByBankAccount(bankAccountId));
    }

    public Optional<Reconciliation> latestReconciliation(BankAccountId bankAccountId) {
        return read("latest reconciliation", () -> ports.reconciliations().findLatest(bankAccountId));
    }

    /**
     * What can be ticked off in a reconciliation: the bank's entries up to the statement date not
     * reconciled before, with the ones already ticked included.
     */
    public List<ReconciliationItem> reconciliationCandidates(ReconciliationId reconciliationId) {
        return read("reconciliation candidates", () -> {
            Reconciliation reconciliation = ports.reconciliations().findById(reconciliationId)
                    .orElseThrow(() -> new IllegalArgumentException("Reconciliation " + reconciliationId.value() + " not found"));
            BankAccount bankAccount = requireBankAccount(reconciliation.bankAccountId());
            ChartOfAccounts chart = chart(bankAccount.chartId());
            Ledger ledger = new Ledger(chart, ports.entries().findPostedForAccount(chart.id(), bankAccount.accountId(), LocalDate.MAX));
            return reconciliationService.candidates(ledger, bankAccount, reconciliation,
                    ports.reconciliations().findReconciledEntries(bankAccount.id()));
        });
    }

    // ==== checks

    /**
     * Checks the balance store against the journal entries it is derived from, account by account
     * and day by day. Reads every entry, so it is slow on large books; run it now and then, not
     * for every report. Fix a difference with {@code AccountingService.rebuildBalances}.
     */
    public BalanceCheck verifyBalances(ChartOfAccountsId chartId) {
        BalanceCheck check = read("balance check", () -> {
            ChartOfAccounts chart = chart(chartId);
            Map<String, DailyTotal> expected = new HashMap<>();
            new Ledger(chart, ports.entries().findPostedUpTo(chartId, LocalDate.MAX)).dailyTotals()
                    .forEach(t -> expected.put(t.accountId().value() + " " + t.date(), t));
            Map<String, DailyTotal> stored = new HashMap<>();
            ports.balances().totalsUpTo(chartId, LocalDate.MAX)
                    .forEach(t -> stored.put(t.accountId().value() + " " + t.date(), t));
            List<String> differences = new ArrayList<>();
            java.util.Set<String> keys = new java.util.TreeSet<>(expected.keySet());
            keys.addAll(stored.keySet());
            for (String key : keys) {
                DailyTotal want = expected.get(key);
                DailyTotal have = stored.get(key);
                if (want == null || have == null || !want.sameAs(have)) {
                    differences.add("account " + key + ": stored " + have + ", entries give " + want);
                }
            }
            Map<String, TaggedTotal> expectedTagged = new HashMap<>();
            new Ledger(chart, ports.entries().findPostedUpTo(chartId, LocalDate.MAX)).taggedTotals()
                    .forEach(t -> expectedTagged.put(TaggedKey.of(t), t));
            Map<String, TaggedTotal> storedTagged = new HashMap<>();
            ports.balances().allTaggedTotals(chartId).forEach(t -> storedTagged.put(TaggedKey.of(t), t));
            java.util.Set<String> taggedKeys = new java.util.TreeSet<>(expectedTagged.keySet());
            taggedKeys.addAll(storedTagged.keySet());
            for (String key : taggedKeys) {
                TaggedTotal want = expectedTagged.get(key);
                TaggedTotal have = storedTagged.get(key);
                if (want == null || have == null || !want.sameAs(have)) {
                    differences.add("tag " + key + ": stored " + have + ", entries give " + want);
                }
            }
            return new BalanceCheck(keys.size() + taggedKeys.size(), differences);
        });
        if (!check.isCorrect()) {
            LOG.log(Level.ERROR, "Balance store of chart {0} disagrees with its entries on {1} account-day(s)",
                    chartId.value(), check.differences().size());
        }
        return check;
    }

    // ==== helpers

    /** "principal=acme 40300 2026-01-10": one tagged account-day. */
    private static final class TaggedKey {
        static String of(TaggedTotal t) {
            return t.tag() + " " + t.total().accountId().value() + " " + t.total().date();
        }
    }

    private <T> T read(String what, Supplier<T> query) {
        long started = System.nanoTime();
        // one unit of work, so everything a report reads comes from the same moment
        java.util.concurrent.atomic.AtomicReference<T> found = new java.util.concurrent.atomic.AtomicReference<>();
        ports.unitOfWork().inTransaction(() -> found.set(query.get()));
        T result = found.get();
        LOG.log(Level.DEBUG, () -> what + " read in " + (System.nanoTime() - started) / 1_000_000 + " ms");
        return result;
    }

    private ChartOfAccounts chart(ChartOfAccountsId id) {
        return ports.charts().findById(Objects.requireNonNull(id, "chartId"))
                .orElseThrow(() -> new IllegalArgumentException("Chart of accounts " + id.value() + " not found"));
    }

    private BankAccount requireBankAccount(BankAccountId id) {
        return ports.bankAccounts().findById(Objects.requireNonNull(id, "bankAccountId"))
                .orElseThrow(() -> new IllegalArgumentException("Bank account " + id.value() + " not found"));
    }

    /** The books' balances at the end of {@code asOf}, from the balance store: no entry is read. */
    private Balances balancesUpTo(ChartOfAccountsId chartId, LocalDate asOf) {
        return Balances.of(chart(chartId), ports.balances().totalsUpTo(chartId, asOf));
    }

    /** The period's entries only, with opening balances from the balance store. */
    private GeneralLedger periodLedger(ChartOfAccountsId chartId, LocalDate from, LocalDate to) {
        ChartOfAccounts chart = chart(chartId);
        Ledger period = new Ledger(chart, ports.entries().findPosted(chartId, from, to));
        Balances openings = from.equals(LocalDate.MIN) ? Balances.of(chart, List.of())
                : Balances.of(chart, ports.balances().totalsUpTo(chartId, from.minusDays(1)));
        return period.generalLedger(from, to, openings);
    }
}
