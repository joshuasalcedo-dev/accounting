package io.joshuasalcedo.accounting.application;

import java.util.Map;
import java.time.YearMonth;
import io.joshuasalcedo.accounting.application.dto.DepreciationSchedule;
import io.joshuasalcedo.accounting.domain.core.money.ExchangeRate;
import io.joshuasalcedo.accounting.domain.core.TransactionId;
import io.joshuasalcedo.accounting.domain.Side;
import io.joshuasalcedo.accounting.domain.DomainClock;
import io.joshuasalcedo.accounting.application.dto.TransactionRecord;
import io.joshuasalcedo.accounting.application.dto.AuditRecord;
import io.joshuasalcedo.accounting.domain.core.ledger.TaggedTotal;
import io.joshuasalcedo.accounting.domain.core.Tag;
import io.joshuasalcedo.accounting.domain.bank.statement.StatementLine;
import io.joshuasalcedo.accounting.domain.bank.rule.RuleAction;
import io.joshuasalcedo.accounting.domain.core.ledger.ForeignExchangeRevaluation;
import io.joshuasalcedo.accounting.domain.core.account.DetailType;
import io.joshuasalcedo.accounting.domain.bank.review.AutoReview;
import io.joshuasalcedo.accounting.domain.bank.review.ImportResult;
import io.joshuasalcedo.accounting.domain.bank.review.Reviewed;
import io.joshuasalcedo.accounting.application.dto.AddBankAccountCommand;
import io.joshuasalcedo.accounting.application.repository.AuditSink;
import io.joshuasalcedo.accounting.application.dto.BusinessProperty;
import io.joshuasalcedo.accounting.application.dto.BusinessSetup;
import io.joshuasalcedo.accounting.application.dto.Industry;
import io.joshuasalcedo.accounting.application.template.ChartTemplate;
import io.joshuasalcedo.accounting.domain.Aggregate;
import io.joshuasalcedo.accounting.domain.DomainEvent;
import io.joshuasalcedo.accounting.domain.bank.entity.BankAccount;
import io.joshuasalcedo.accounting.domain.bank.entity.BankAccountId;
import io.joshuasalcedo.accounting.domain.bank.entity.BankTransaction;
import io.joshuasalcedo.accounting.domain.bank.entity.BankTransactionId;
import io.joshuasalcedo.accounting.domain.bank.service.ReconciledEntries;
import io.joshuasalcedo.accounting.domain.bank.reconciliation.Reconciliation;
import io.joshuasalcedo.accounting.domain.bank.reconciliation.ReconciliationId;
import io.joshuasalcedo.accounting.domain.bank.reconciliation.ReconciliationItem;
import io.joshuasalcedo.accounting.domain.bank.service.ReconciliationService;
import io.joshuasalcedo.accounting.domain.bank.rule.AutoAcceptPolicy;
import io.joshuasalcedo.accounting.domain.bank.rule.AutoAddScope;
import io.joshuasalcedo.accounting.domain.bank.rule.EntryTemplate;
import io.joshuasalcedo.accounting.domain.bank.rule.ImportRule;
import io.joshuasalcedo.accounting.domain.bank.service.ImportRuleEngine;
import io.joshuasalcedo.accounting.domain.bank.rule.ImportRuleId;
import io.joshuasalcedo.accounting.domain.bank.rule.ReviewSuggester;
import io.joshuasalcedo.accounting.domain.bank.rule.Suggestion;
import io.joshuasalcedo.accounting.domain.bank.service.BankAccountService;
import io.joshuasalcedo.accounting.domain.bank.service.BankReviewService;
import io.joshuasalcedo.accounting.domain.bank.statement.BankStatement;
import io.joshuasalcedo.accounting.domain.bank.service.BankStatementImport;
import io.joshuasalcedo.accounting.domain.core.account.Account;
import io.joshuasalcedo.accounting.domain.core.account.AccountId;
import io.joshuasalcedo.accounting.domain.core.account.ChartOfAccounts;
import io.joshuasalcedo.accounting.domain.core.account.ChartOfAccountsId;
import io.joshuasalcedo.accounting.domain.core.journal.JournalEntry;
import io.joshuasalcedo.accounting.domain.core.journal.JournalEntryId;
import io.joshuasalcedo.accounting.domain.core.journal.JournalEvent;
import io.joshuasalcedo.accounting.domain.core.ledger.Balances;
import io.joshuasalcedo.accounting.domain.core.ledger.DailyTotal;
import io.joshuasalcedo.accounting.domain.core.ledger.Ledger;
import io.joshuasalcedo.accounting.domain.core.money.Currency;
import io.joshuasalcedo.accounting.domain.core.money.FiatCurrency;
import io.joshuasalcedo.accounting.domain.core.service.ChartOfAccountsService;
import io.joshuasalcedo.accounting.domain.core.service.JournalService;
import io.joshuasalcedo.accounting.domain.core.service.YearEndService;

import java.lang.System.Logger;
import java.lang.System.Logger.Level;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;

/**
 * The one entry point for changing the books. Every method is one use case: it loads what it
 * needs, lets the domain decide, saves everything that changed in one transaction, and only then
 * publishes the events, so nothing is announced that was not saved. The events also go to the
 * {@link AuditSink}, on a background thread nobody waits for.
 *
 * <p>It logs through {@link System.Logger} (logger name {@code io.joshuasalcedo.accounting}), which
 * the application can route to SLF4J, Log4j or anything else. It is quiet by default: every change
 * and every refused request (a closed period, an unbalanced entry) is logged at DEBUG, with ids and
 * counts only; a statement that could not be imported, or a failing audit sink, at WARNING;
 * anything unexpected at ERROR.
 *
 * <p>Reading (reports, lists, the review queue) is not done here.
 */
public class AccountingService implements AutoCloseable {

    private static final Logger LOG = System.getLogger("io.joshuasalcedo.accounting");
    private static final LocalDate ALL_TIME = LocalDate.MAX;

    /** Posts to the audit sink in commit order, off the caller's thread; closed by {@link #close()}. */
    private final java.util.concurrent.ExecutorService audit;
    /** Who the changes are made by, for the audit. */
    private final String actor;

    private final AccountingPorts ports;
    private final ChartOfAccountsService chartService = new ChartOfAccountsService();
    private final JournalService journalService = new JournalService();
    private final YearEndService yearEndService = new YearEndService();
    private final BankAccountService bankAccountService = new BankAccountService();
    private final BankStatementImport statementImport = new BankStatementImport();
    private final BankReviewService reviewService = new BankReviewService();
    private final ImportRuleEngine ruleEngine = new ImportRuleEngine();
    private final ReconciliationService reconciliationService = new ReconciliationService();

    public AccountingService(AccountingPorts ports) {
        this(ports, "system", java.util.concurrent.Executors.newSingleThreadExecutor(r -> {
            Thread thread = new Thread(r, "accounting-audit");
            thread.setDaemon(true);
            return thread;
        }));
    }

    private AccountingService(AccountingPorts ports, String actor, java.util.concurrent.ExecutorService audit) {
        this.ports = Objects.requireNonNull(ports, "ports");
        this.actor = Objects.requireNonNull(actor, "actor");
        this.audit = audit;
    }

    /**
     * This service, making its changes on behalf of {@code actor} (a user name or id, or a system
     * such as "bank-feed"), so every change in the audit shows who made it, e.g.
     * {@code accounting.actingAs(currentUser).postEntry(...)}. Cheap: it shares everything with this one.
     */
    public AccountingService actingAs(String actor) {
        Objects.requireNonNull(actor, "actor");
        if (actor.isBlank()) {
            throw new IllegalArgumentException("Say who is acting");
        }
        return new AccountingService(ports, actor.strip(), audit);
    }

    /** Who this service's changes are made by; "system" unless set with {@link #actingAs}. */
    public String actor() {
        return actor;
    }

    // ==== the books

    /** The industries a business can start from, for a set-up screen. */
    public List<Industry> industries() {
        return ports.templates().industries();
    }

    /**
     * Sets up a business's own chart of accounts from its industry's starter template, every
     * account in its main currency.
     *
     * @throws IllegalArgumentException if there is no template for the industry
     */
    public ChartOfAccounts createChartOfAccounts(BusinessProperty business) {
        Objects.requireNonNull(business, "business");
        String industry = Objects.requireNonNull(business.industry(), "industry").code();
        ChartTemplate template = ports.templates().findByIndustry(industry)
                .orElseThrow(() -> new IllegalArgumentException("There is no starter chart for industry " + industry));
        ChartOfAccounts chart = change("create chart of accounts", saved -> saved.add(
                chartService.create(business.mainCurrency(), template.toAccounts(business.mainCurrency()))));
        LOG.log(Level.DEBUG, "Created chart {0} for industry {1} in {2} with {3} accounts",
                chart.id().value(), industry, chart.baseCurrency().code(), chart.accounts().size());
        return chart;
    }

    /** Sets up a chart from the general business template; more currencies can be enabled later. */
    public ChartOfAccounts createChartOfAccounts(FiatCurrency mainCurrency) {
        Industry general = ports.templates().industries().stream()
                .filter(i -> i.code().equals(Industry.GENERAL)).findFirst()
                .orElseThrow(() -> new IllegalStateException("The general starter chart is missing"));
        return createChartOfAccounts(new BusinessProperty(mainCurrency, general));
    }

    /**
     * Makes sure the business's books exist, as configured: safe to call on every start. The
     * first time, it creates them from the industry's starter chart with {@code setup.chartId()}
     * and enables the extra currencies. After that, it only enables a currency added to the
     * configuration since; it never re-creates or changes the accounts.
     *
     * @throws IllegalStateException    if the books exist in another base currency than configured
     * @throws IllegalArgumentException if there is no starter chart for the industry
     */
    public ChartOfAccounts setUpBooks(BusinessSetup setup) {
        Objects.requireNonNull(setup, "setup");
        boolean[] created = {false};
        ChartOfAccounts chart = change("set up books", saved -> {
            Optional<ChartOfAccounts> existing = ports.charts().findById(setup.chartId());
            ChartOfAccounts books;
            if (existing.isPresent()) {
                books = existing.get();
                if (!books.baseCurrency().equals(setup.baseCurrency())) {
                    throw new IllegalStateException("The books " + setup.chartId().value() + " are kept in "
                            + books.baseCurrency().code() + ", not " + setup.baseCurrency().code()
                            + "; the base currency cannot change");
                }
            } else {
                ChartTemplate template = ports.templates().findByIndustry(setup.industry())
                        .orElseThrow(() -> new IllegalArgumentException("There is no starter chart for industry " + setup.industry()));
                books = chartService.create(setup.chartId(), setup.baseCurrency(), template.toAccounts(setup.baseCurrency()));
                created[0] = true;
            }
            boolean changed = created[0];
            for (Currency currency : setup.currencies()) {
                if (!books.isEnabled(currency)) {
                    books.enableCurrency(currency);
                    changed = true;
                }
            }
            return changed ? saved.add(books) : books;
        });
        LOG.log(Level.DEBUG, created[0] ? "Created books {0} from the {1} starter chart" : "Books {0} are set up",
                setup.chartId().value(), setup.industry());
        return chart;
    }

    public void addAccount(ChartOfAccountsId chartId, Account account) {
        change("add account", saved -> {
            ChartOfAccounts chart = saved.add(chart(chartId));
            chart.add(account);
            return chart;
        });
        LOG.log(Level.DEBUG, "Added account {0} to chart {1}", account.id(), chartId.value());
    }

    /**
     * Adds an account without choosing its code: it gets the next free code of the detail type's
     * account type, in the base currency. E.g. a product's own income account:
     * {@code addAccount(chartId, "Premium chat package", DetailType.Income.SERVICE_FEE_INCOME)}.
     *
     * @return the new account, with its code
     */
    public Account addAccount(ChartOfAccountsId chartId, String name, DetailType detail) {
        Objects.requireNonNull(detail, "detail");
        Account added = change("add account", saved -> {
            ChartOfAccounts chart = saved.add(chart(chartId));
            Account account = Account.create(chart.nextFreeId(detail.type()), detail, name, chart.baseCurrency());
            chart.add(account);
            return account;
        });
        LOG.log(Level.DEBUG, "Added account {0} to chart {1}", added.id(), chartId.value());
        return added;
    }

    /**
     * Adds an account under {@code parentId} without choosing its code: same type, detail and
     * currency as the parent, and the next free code after it (e.g. 40010 under 40000 Sales).
     *
     * @return the new account, with its code
     */
    public Account addSubAccount(ChartOfAccountsId chartId, AccountId parentId, String name) {
        Account added = change("add sub-account", saved -> {
            ChartOfAccounts chart = saved.add(chart(chartId));
            Account parent = chart.find(Objects.requireNonNull(parentId, "parentId"))
                    .orElseThrow(() -> new IllegalArgumentException("Account " + parentId + " is not in the chart"));
            Account account = Account.create(chart.nextFreeIdUnder(parentId), parent.detailType(), name, parent.currency());
            chart.addUnder(parentId, account);
            return chart.find(account.id()).orElseThrow();
        });
        LOG.log(Level.DEBUG, "Added account {0} under {1} in chart {2}", added.id(), parentId, chartId.value());
        return added;
    }

    /**
     * Removes an account that was never used: nothing ever posted to it, no bank account linked to
     * it, no import rule booking to it, no child accounts. A used account is deactivated instead.
     */
    public void removeAccount(ChartOfAccountsId chartId, AccountId accountId) {
        change("remove account", saved -> {
            ChartOfAccounts chart = saved.add(chart(chartId));
            if (balances(chart, ALL_TIME).hasActivity(accountId)) {
                throw new IllegalStateException("Account " + accountId + " has postings; deactivate it instead");
            }
            if (ports.bankAccounts().findByAccount(chartId, accountId).isPresent()) {
                throw new IllegalStateException("Account " + accountId + " is linked to a bank account");
            }
            ports.rules().findByChart(chartId).stream()
                    .filter(rule -> rule.definition().action() instanceof RuleAction.Categorize c
                            && c.template().accounts().contains(accountId))
                    .findFirst().ifPresent(rule -> {
                        throw new IllegalStateException("Import rule " + rule.name() + " books to account " + accountId);
                    });
            chart.remove(accountId, (books, account) -> true);
            return chart;
        });
        LOG.log(Level.DEBUG, "Removed account {0} from chart {1}", accountId, chartId.value());
    }

    public void addAccountUnder(ChartOfAccountsId chartId, AccountId parentId, Account account) {
        change("add account", saved -> {
            ChartOfAccounts chart = saved.add(chart(chartId));
            chart.addUnder(parentId, account);
            return chart;
        });
        LOG.log(Level.DEBUG, "Added account {0} under {1} in chart {2}", account.id(), parentId, chartId.value());
    }

    public void renameAccount(ChartOfAccountsId chartId, AccountId accountId, String newName) {
        change("rename account", saved -> {
            ChartOfAccounts chart = saved.add(chart(chartId));
            chart.rename(accountId, newName);
            return chart;
        });
        LOG.log(Level.DEBUG, "Renamed account {0} in chart {1}", accountId, chartId.value());
    }

    /** Deactivates an account, refused while it still holds a balance at {@code asOf}. */
    public void deactivateAccount(ChartOfAccountsId chartId, AccountId accountId, LocalDate asOf) {
        change("deactivate account", saved -> {
            ChartOfAccounts chart = saved.add(chart(chartId));
            Balances everything = balances(chart, ALL_TIME);
            if (everything.balance(accountId, ALL_TIME).signum() != 0 || everything.foreignBalance(accountId, ALL_TIME).signum() != 0) {
                throw new IllegalStateException("Account " + accountId + " has a balance from postings after " + asOf
                        + "; move it before deactivating");
            }
            Balances balances = balances(chart, asOf);
            chartService.deactivate(chart, accountId, asOf, balances::balance, balances::foreignBalance);
            return chart;
        });
        LOG.log(Level.DEBUG, "Deactivated account {0} in chart {1}", accountId, chartId.value());
    }

    public void reactivateAccount(ChartOfAccountsId chartId, AccountId accountId) {
        change("reactivate account", saved -> {
            ChartOfAccounts chart = saved.add(chart(chartId));
            chart.reactivate(accountId);
            return chart;
        });
        LOG.log(Level.DEBUG, "Reactivated account {0} in chart {1}", accountId, chartId.value());
    }

    public void enableCurrency(ChartOfAccountsId chartId, Currency currency) {
        change("enable currency", saved -> {
            ChartOfAccounts chart = saved.add(chart(chartId));
            chart.enableCurrency(currency);
            return chart;
        });
        LOG.log(Level.DEBUG, "Enabled {0} in chart {1}", currency.code(), chartId.value());
    }

    /** Disables a currency no account uses any more. */
    public void disableCurrency(ChartOfAccountsId chartId, Currency currency) {
        change("disable currency", saved -> {
            ChartOfAccounts chart = saved.add(chart(chartId));
            chart.disableCurrency(currency);
            return chart;
        });
        LOG.log(Level.DEBUG, "Disabled {0} in chart {1}", currency.code(), chartId.value());
    }

    /**
     * Revalues every foreign-currency cash, receivable and payable balance at the day's rate (IAS
     * 21), booking the difference on {@code gainOrLoss}, usually at month end.
     *
     * @return the posted revaluation entry, or empty if no balance moved
     */
    public Optional<JournalEntry> revalueForeignCurrency(ChartOfAccountsId chartId, LocalDate asOf, AccountId gainOrLoss) {
        Optional<JournalEntry> posted = change("revalue foreign currency", saved -> {
            ChartOfAccounts chart = chart(chartId);
            Account account = chart.find(Objects.requireNonNull(gainOrLoss, "gainOrLoss"))
                    .orElseThrow(() -> new IllegalArgumentException("Account " + gainOrLoss + " is not in the chart"));
            Optional<JournalEntry> entry = ForeignExchangeRevaluation.draft(balances(chart, asOf), asOf, ports.rates(), account);
            entry.ifPresent(e -> {
                journalService.post(chart, e, ports.entries()::findByReferenceId);
                saved.add(e);
            });
            return entry;
        });
        LOG.log(Level.DEBUG, "Revalued foreign balances of chart {0} as of {1}{2}", chartId.value(), asOf,
                posted.map(e -> ": entry " + e.id().value()).orElse(": nothing moved"));
        return posted;
    }

    /** Closes the books through {@code date}, e.g. after a month is done; nothing can be posted on or before it. */
    public void closeBooksThrough(ChartOfAccountsId chartId, LocalDate date) {
        change("close books", saved -> {
            ChartOfAccounts chart = saved.add(chart(chartId));
            chart.closeBooksThrough(date);
            return chart;
        });
        LOG.log(Level.DEBUG, "Closed chart {0} through {1}", chartId.value(), date);
    }

    /** Moves the closed date back to {@code stillClosedThrough}, or opens everything if null. */
    public void reopenBooks(ChartOfAccountsId chartId, LocalDate stillClosedThrough) {
        change("reopen books", saved -> {
            ChartOfAccounts chart = saved.add(chart(chartId));
            chart.reopenBooks(stillClosedThrough);
            return chart;
        });
        LOG.log(Level.DEBUG, "Reopened chart {0}; now closed through {1}", chartId.value(), stillClosedThrough);
    }

    /** Closes the year into {@code retainedEarnings} and closes the books through {@code yearEnd}. */
    public Optional<JournalEntry> closeYear(ChartOfAccountsId chartId, LocalDate yearEnd, AccountId retainedEarnings) {
        Optional<JournalEntry> closing = change("close year", saved -> {
            ChartOfAccounts chart = saved.add(chart(chartId));
            YearEndService.YearClosed closed = yearEndService.closeYear(chart, balances(chart, yearEnd), yearEnd, retainedEarnings);
            closed.closingEntry().ifPresent(saved::addFirst); // saved before the books are closed on its date
            return closed.closingEntry();
        });
        LOG.log(Level.DEBUG, "Closed year ending {0} in chart {1}{2}", yearEnd, chartId.value(),
                closing.map(e -> " with closing entry " + e.id().value()).orElse(", nothing to close"));
        return closing;
    }

    /** Reopens a closed year: voids its closing entry and moves the closed date back. */
    public void reopenYear(ChartOfAccountsId chartId, LocalDate yearEnd, LocalDate stillClosedThrough, String reason) {
        change("reopen year", saved -> {
            ChartOfAccounts chart = saved.add(chart(chartId));
            JournalEntry closing = ports.entries().findPosted(chartId, yearEnd, yearEnd).stream()
                    .filter(e -> e.isClosing() && e.status() == JournalEntry.Status.POSTED && e.reversalOf().isEmpty())
                    .findFirst().orElse(null);
            yearEndService.reopenYear(chart, yearEnd, closing, stillClosedThrough, reason).entries().forEach(saved::add);
            return chart;
        });
        LOG.log(Level.DEBUG, "Reopened year ending {0} in chart {1}", yearEnd, chartId.value());
    }

    /**
     * Rebuilds the books' balance store from their journal entries, e.g. for a database from
     * before the store existed, or after {@code ReportingService.verifyBalances} found a difference.
     */
    public void rebuildBalances(ChartOfAccountsId chartId) {
        int days = change("rebuild balances", saved -> {
            ChartOfAccounts chart = chart(chartId);
            Ledger ledger = ledger(chart, ALL_TIME);
            List<DailyTotal> totals = ledger.dailyTotals();
            ports.balances().replace(chartId, totals);
            ports.balances().replaceTagged(chartId, ledger.taggedTotals());
            return totals.size();
        });
        LOG.log(Level.INFO, "Rebuilt the balances of chart {0}: {1} account-days", chartId.value(), days);
    }

    // ==== journal entries

    /**
     * Posts a draft entry, refusing a reference already used by another live entry.
     *
     * @param draft built with {@code JournalEntry.create(chart, ...)}
     */
    public JournalEntry postEntry(ChartOfAccountsId chartId, JournalEntry draft) {
        change("post entry", saved -> {
            ChartOfAccounts chart = chart(chartId);
            journalService.post(chart, draft, ports.entries()::findByReferenceId);
            refuseOverdraft(chart, draft);
            return saved.add(draft);
        });
        LOG.log(Level.DEBUG, "Posted entry {0} in chart {1} dated {2}", draft.id().value(), chartId.value(), draft.date());
        return draft;
    }

    /**
     * Books a business transaction from outside the bank feed (a sale on credit, a bill, an
     * accrual, a commission earned) as one posted journal entry. Safe to repeat: recording the same
     * key in the same books again books nothing and returns the entry the first one made, so a
     * retry after a timeout never books twice.
     *
     * <p>Lines on an account kept in another currency give the amount in that currency; it is
     * converted at the day's exchange rate.
     *
     * @return the posted entry, new or the one recorded before under the same key
     * @throws IllegalArgumentException if an account is not in the books or is inactive
     * @throws IllegalStateException    if it does not balance, the period is closed, or the reference
     *                                  is already used by another entry
     */
    public JournalEntry record(ChartOfAccountsId chartId, TransactionRecord transaction) {
        Objects.requireNonNull(transaction, "transaction");
        TransactionId id = transactionIdOf(chartId, transaction.key());
        boolean[] isNew = {false};
        JournalEntry entry = change("record transaction", saved -> {
            Optional<JournalEntry> before = ports.entries().findByTransactionId(id).stream()
                    .filter(e -> e.chartId().equals(chartId) && e.reversalOf().isEmpty())
                    .findFirst();
            if (before.isPresent()) {
                return before.get(); // already recorded under this key: nothing more to book
            }
            ChartOfAccounts chart = chart(chartId);
            JournalEntry draft = JournalEntry.create(chart, transaction.date(), transaction.description(), id);
            if (transaction.reference() != null) {
                draft.withReference(transaction.reference());
            }
            draft.tagAll(transaction.tags().toArray(Tag[]::new));
            for (TransactionRecord.Line line : transaction.lines()) {
                Account account = chart.find(line.accountId()).orElseThrow(() ->
                        new IllegalArgumentException("Account " + line.accountId() + " is not in the chart"));
                Tag[] tags = line.tags().toArray(Tag[]::new);
                if (account.currency().equals(chart.baseCurrency())) {
                    draft.debitOrCredit(account, line.side(), line.amount(), tags);
                } else {
                    ExchangeRate rate = ports.rates().require(account.currency(), chart.baseCurrency(), transaction.date());
                    if (line.side() == Side.DEBIT) {
                        draft.debit(account, line.amount(), rate, tags);
                    } else {
                        draft.credit(account, line.amount(), rate, tags);
                    }
                }
            }
            journalService.post(chart, draft, ports.entries()::findByReferenceId);
            refuseOverdraft(chart, draft);
            isNew[0] = true;
            return saved.add(draft);
        });
        LOG.log(Level.DEBUG, isNew[0] ? "Recorded {0} as entry {1}" : "{0} was already recorded as entry {1}",
                transaction.key(), entry.id().value());
        return entry;
    }

    /**
     * Brings in the balances the business had when it started using these books, e.g. from a
     * spreadsheet or another system: one entry dated {@code asOf}, each balance on its account's
     * normal side (a positive amount is what the account normally holds: cash you have, a loan you
     * owe), the difference to Opening balance equity. Recording it again for the same date books
     * nothing. For an account kept in another currency, give its balance in that currency.
     *
     * @throws IllegalStateException if the books have no Opening balance equity account
     */
    public JournalEntry recordOpeningBalances(ChartOfAccountsId chartId, LocalDate asOf, Map<AccountId, BigDecimal> balances) {
        Objects.requireNonNull(balances, "balances");
        ChartOfAccounts chart = chart(chartId);
        Account openingEquity = chart.accounts().stream()
                .filter(a -> a.detailType() == DetailType.OwnersEquity.OPENING_BALANCE_EQUITY && a.isActive())
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("The books have no Opening balance equity account; add one first"));
        List<TransactionRecord.Line> lines = new ArrayList<>();
        BigDecimal debits = BigDecimal.ZERO;
        for (Map.Entry<AccountId, BigDecimal> balance : balances.entrySet().stream().sorted(Map.Entry.comparingByKey(java.util.Comparator.comparing(AccountId::value))).toList()) {
            if (balance.getValue().signum() == 0) {
                continue;
            }
            Account account = chart.find(balance.getKey()).orElseThrow(() ->
                    new IllegalArgumentException("Account " + balance.getKey() + " is not in the chart"));
            Side side = balance.getValue().signum() > 0 ? account.normalSide() : account.normalSide().opposite();
            BigDecimal amount = balance.getValue().abs();
            lines.add(new TransactionRecord.Line(account.id(), side, amount, List.of()));
            // the balancing amount is kept in Opening balance equity's own currency: a balance in that currency adds as
            // it is; any other goes through the base currency
            BigDecimal inEquity;
            if (account.currency().equals(openingEquity.currency())) {
                inEquity = amount;
            } else {
                BigDecimal base = account.currency().equals(chart.baseCurrency()) ? amount
                        : ports.rates().require(account.currency(), chart.baseCurrency(), asOf).convert(amount);
                inEquity = openingEquity.currency().equals(chart.baseCurrency()) ? base
                        : ports.rates().require(chart.baseCurrency(), openingEquity.currency(), asOf).convert(base);
            }
            debits = side == Side.DEBIT ? debits.add(inEquity) : debits.subtract(inEquity);
        }
        if (debits.signum() != 0) {
            lines.add(new TransactionRecord.Line(openingEquity.id(), debits.signum() > 0 ? Side.CREDIT : Side.DEBIT,
                    debits.abs(), List.of()));
        }
        return record(chartId, new TransactionRecord("opening-balances-" + asOf, asOf, "Opening balances as of " + asOf,
                null, lines, List.of()));
    }

    /**
     * Books one month of a depreciation schedule. Booking the same asset and month again books
     * nothing.
     *
     * @return the month's entry, or empty when the month is outside the schedule
     */
    public Optional<JournalEntry> depreciate(ChartOfAccountsId chartId, DepreciationSchedule schedule, YearMonth month) {
        Objects.requireNonNull(schedule, "schedule");
        return schedule.recordFor(Objects.requireNonNull(month, "month")).map(r -> record(chartId, r));
    }

    /** The entry recorded under {@code key} in these books, if any. */
    public Optional<JournalEntry> recorded(ChartOfAccountsId chartId, String key) {
        return ports.entries().findByTransactionId(transactionIdOf(chartId, key)).stream()
                .filter(e -> e.chartId().equals(chartId) && e.reversalOf().isEmpty())
                .findFirst();
    }

    /** The same key in the same books always gives the same transaction id. */
    private static TransactionId transactionIdOf(ChartOfAccountsId chartId, String key) {
        Objects.requireNonNull(chartId, "chartId");
        String name = "accounting-record|" + chartId.value() + "|" + Objects.requireNonNull(key, "key").strip();
        return new TransactionId(java.util.UUID.nameUUIDFromBytes(name.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
    }

    /** Voids a posted entry with a reversal dated {@code date}; refused if it is reconciled. */
    public JournalEntry voidEntry(ChartOfAccountsId chartId, JournalEntryId entryId, LocalDate date, String reason) {
        JournalEntry reversal = change("void entry", saved -> {
            ChartOfAccounts chart = chart(chartId);
            JournalEntry entry = entry(entryId);
            ports.bankTransactions().findByJournalEntry(entryId).stream().findFirst().ifPresent(t -> {
                throw new IllegalStateException("Entry " + entryId.value() + " books bank transaction " + t.id().value()
                        + "; reopen that transaction instead, so the bank line goes back to review");
            });
            JournalService.Voided voided = journalService.voidEntry(chart, entry, date, reason, reconciled().asEntryLock());
            voided.toSave().forEach(saved::add);
            return voided.reversal();
        });
        LOG.log(Level.DEBUG, "Voided entry {0} with reversal {1}", entryId.value(), reversal.id().value());
        return reversal;
    }

    // ==== bank accounts

    /** Links a real bank account to a ledger account already in the chart. */
    public BankAccount addBankAccount(ChartOfAccountsId chartId, AddBankAccountCommand command) {
        Objects.requireNonNull(command, "command");
        BankAccount bankAccount = change("add bank account", saved -> saved.add(bankAccountService.create(
                chart(chartId), command.ledgerAccountId(), ports.bankAccounts()::findByAccount,
                command.bankName(), command.branch(), command.accountHolder(), command.lastFourDigits())));
        LOG.log(Level.DEBUG, "Added bank account {0} on ledger account {1} in chart {2}",
                bankAccount.id().value(), command.ledgerAccountId(), chartId.value());
        return bankAccount;
    }

    /**
     * Opens a bank account in one step: adds its new ledger account under {@code parentId} (null
     * for top level) and links the bank account to it.
     */
    public BankAccount openBankAccount(ChartOfAccountsId chartId, AccountId parentId, Account ledgerAccount,
                                       String bankName, String branch, String accountHolder, String lastFourDigits) {
        BankAccount bankAccount = change("open bank account", saved -> {
            ChartOfAccounts chart = saved.add(chart(chartId));
            return saved.add(bankAccountService.openBankAccount(chart, parentId, ledgerAccount,
                    ports.bankAccounts()::findByAccount, bankName, branch, accountHolder, lastFourDigits));
        });
        LOG.log(Level.DEBUG, "Opened bank account {0} with new ledger account {1} in chart {2}",
                bankAccount.id().value(), ledgerAccount.id(), chartId.value());
        return bankAccount;
    }

    public void changeBankAccountDetails(BankAccountId bankAccountId, String bankName, String branch, String accountHolder) {
        change("change bank account", saved -> {
            BankAccount bankAccount = saved.add(bankAccount(bankAccountId));
            bankAccount.changeDetails(bankName, branch, accountHolder);
            return bankAccount;
        });
        LOG.log(Level.DEBUG, "Changed details of bank account {0}", bankAccountId.value());
    }

    // ==== importing and reviewing bank transactions

    /**
     * Checks and imports a statement. Lines imported before are skipped. If the statement has
     * problems (a broken running balance, a wrong currency), nothing is imported and the problems
     * come back to show.
     */
    public ImportResult importStatement(BankAccountId bankAccountId, BankStatement statement) {
        ImportResult result = change("import statement", saved -> {
            BankAccount bankAccount = bankAccount(bankAccountId);
            ImportResult imported = statementImport.importStatement(
                    chart(bankAccount.chartId()), bankAccount, statement, ports.bankTransactions()::existsByImportKey);
            imported.imported().forEach(saved::add);
            return imported;
        });
        if (result.hasProblems()) {
            LOG.log(Level.WARNING, "Statement for bank account {0} from {1} was not imported: {2} problem(s)",
                    bankAccountId.value(), statement.source(), result.problems().size());
        } else {
            LOG.log(Level.DEBUG, "Imported {0} transaction(s) into bank account {1} from {2}; skipped {3} already imported",
                    result.imported().size(), bankAccountId.value(), statement.source(), result.skipped().size());
        }
        return result;
    }

    /**
     * Imports lines without a statement around them, e.g. from a bank's API, where there are no
     * opening and closing balances to check. Lines imported before are skipped.
     */
    public ImportResult importLines(BankAccountId bankAccountId, List<StatementLine> lines) {
        ImportResult result = change("import lines", saved -> {
            BankAccount bankAccount = bankAccount(bankAccountId);
            ImportResult imported = statementImport.importLines(chart(bankAccount.chartId()), bankAccount, lines,
                    ports.bankTransactions()::existsByImportKey);
            imported.imported().forEach(saved::add);
            return imported;
        });
        LOG.log(Level.DEBUG, "Imported {0} line(s) into bank account {1}; skipped {2} already imported",
                result.imported().size(), bankAccountId.value(), result.skipped().size());
        return result;
    }

    /**
     * Runs the bank account's rules over every transaction waiting for review, and adds the ones
     * {@code policy} and {@code scope} allow without a person. The rest keep waiting, with the
     * suggestion found, if any.
     */
    public List<AutoReview> autoReview(BankAccountId bankAccountId, AutoAcceptPolicy policy,
                                                         AutoAddScope scope) {
        return autoReview(bankAccountId, null, policy, scope);
    }

    /**
     * As {@link #autoReview(BankAccountId, AutoAcceptPolicy, AutoAddScope)}, asking {@code extra}
     * (e.g. the AI bookkeeper) when no rule matches.
     */
    public List<AutoReview> autoReview(BankAccountId bankAccountId, ReviewSuggester extra,
                                                         AutoAcceptPolicy policy, AutoAddScope scope) {
        BankAccount bank = bankAccount(bankAccountId);
        List<ImportRule> rules = ports.rules().findByChart(bank.chartId()).stream().filter(ImportRule::isEnabled).toList();
        ReviewSuggester rulesFirst = ruleEngine.suggester(rules);
        ReviewSuggester suggester = extra == null ? rulesFirst : ReviewSuggester.firstOf(rulesFirst, extra);
        List<AutoReview> results = new ArrayList<>();
        for (BankTransaction waiting : ports.bankTransactions().findForReview(bankAccountId)) {
            // ask first, outside any transaction: a suggester (e.g. an AI) may be slow or remote
            Optional<Suggestion> suggestion = suggester.suggest(waiting);
            // then each transaction on its own, so one failure leaves the others done
            results.add(change("auto-review", saved -> {
                BankAccount bankAccount = bankAccount(bankAccountId);
                BankTransaction transaction = bankTransaction(waiting.id());
                AutoReview review = reviewService.autoReview(chart(bankAccount.chartId()), bankAccount, transaction,
                        t -> suggestion, policy, scope, ports.rates());
                review.reviewed().ifPresent(done -> saveReviewed(saved, done));
                return review;
            }));
        }
        long added = results.stream().filter(r -> !r.waitsForReview()).count();
        LOG.log(Level.DEBUG, "Auto-reviewed {0} transaction(s) of bank account {1}: {2} done, {3} waiting for review",
                results.size(), bankAccountId.value(), added, results.size() - added);
        return results;
    }

    /** Adds a transaction to the books as {@code template} says. */
    public Reviewed addTransaction(BankTransactionId transactionId, EntryTemplate template) {
        return addTransaction(transactionId, template, new Tag[0]);
    }

    /** Adds a transaction to the books as {@code template} says, tagging every line, e.g. {@code principal=acme}. */
    public Reviewed addTransaction(BankTransactionId transactionId, EntryTemplate template, Tag... tags) {
        return review("add", transactionId, (chart, bankAccount, transaction) ->
                reviewService.add(chart, bankAccount, transaction, template, ports.rates(), List.of(tags)));
    }

    /** A person accepts a suggestion from a rule or the AI. */
    public Reviewed acceptSuggestion(BankTransactionId transactionId, Suggestion suggestion) {
        return review("accept", transactionId, (chart, bankAccount, transaction) ->
                reviewService.accept(chart, bankAccount, transaction, suggestion, ports.rates()));
    }

    /** Matches a transaction to an entry already in the books, e.g. a recorded customer payment. */
    public Reviewed matchTransaction(BankTransactionId transactionId, JournalEntryId entryId) {
        return review("match", transactionId, (chart, bankAccount, transaction) ->
                reviewService.match(chart, bankAccount, transaction, entry(entryId),
                        ports.bankTransactions()::findByJournalEntry));
    }

    /** Records a transfer to or from another of your bank accounts in the same currency. */
    public Reviewed transfer(BankTransactionId transactionId, BankAccountId otherBankAccountId) {
        return review("transfer", transactionId, (chart, bankAccount, transaction) ->
                reviewService.transfer(chart, bankAccount, transaction, bankAccount(otherBankAccountId), ports.rates()));
    }

    /**
     * Records a transfer to or from another of your bank accounts in another currency, booking the
     * exchange difference on {@code exchangeDifferences}.
     */
    public Reviewed transfer(BankTransactionId transactionId, BankAccountId otherBankAccountId,
                                               BigDecimal otherAmount, AccountId exchangeDifferences) {
        return review("transfer", transactionId, (chart, bankAccount, transaction) ->
                reviewService.transfer(chart, bankAccount, transaction, bankAccount(otherBankAccountId),
                        otherAmount, exchangeDifferences, ports.rates()));
    }

    public Reviewed excludeTransaction(BankTransactionId transactionId, String reason) {
        return review("exclude", transactionId, (chart, bankAccount, transaction) ->
                reviewService.exclude(transaction, reason));
    }

    /** Undoes a review; an added transaction's entry is voided by a reversal dated {@code date}. */
    public Reviewed reopenTransaction(BankTransactionId transactionId, LocalDate date, String reason) {
        return review("reopen", transactionId, (chart, bankAccount, transaction) -> {
            JournalEntry added = transaction.status() == BankTransaction.Status.ADDED
                    ? entry(transaction.entryId().orElseThrow()) : null;
            return reviewService.reopen(chart, transaction, added, date, reason, reconciled().asEntryLock());
        });
    }

    // ==== import rules

    public ImportRule createRule(ChartOfAccountsId chartId, ImportRule.Definition definition, int priority) {
        ImportRule rule = change("create rule", saved -> saved.add(ImportRule.create(chart(chartId), definition, priority)));
        LOG.log(Level.DEBUG, "Created import rule {0} in chart {1}", rule.id().value(), chartId.value());
        return rule;
    }

    public void updateRule(ImportRuleId ruleId, ImportRule.Definition definition) {
        changeRule("update", ruleId, rule -> rule.update(chart(rule.chartId()), definition));
    }

    public void changeRulePriority(ImportRuleId ruleId, int priority) {
        changeRule("reprioritise", ruleId, rule -> rule.changePriority(priority));
    }

    public void enableRule(ImportRuleId ruleId) {
        changeRule("enable", ruleId, ImportRule::enable);
    }

    public void disableRule(ImportRuleId ruleId) {
        changeRule("disable", ruleId, ImportRule::disable);
    }

    public void deleteRule(ImportRuleId ruleId) {
        change("delete rule", saved -> {
            ImportRule rule = rule(ruleId);
            rule.delete();
            ports.rules().delete(ruleId);
            saved.removedOne(rule);
            return ruleId;
        });
        LOG.log(Level.DEBUG, "Deleted import rule {0}", ruleId.value());
    }

    // ==== reconciliation

    /** Starts reconciling a statement ending on {@code statementDate} with {@code endingBalance}. */
    public Reconciliation startReconciliation(BankAccountId bankAccountId, LocalDate statementDate, BigDecimal endingBalance) {
        Reconciliation reconciliation = change("start reconciliation", saved -> {
            BankAccount bankAccount = bankAccount(bankAccountId);
            return saved.add(reconciliationService.start(chart(bankAccount.chartId()), bankAccount,
                    ports.reconciliations().findLatest(bankAccountId), statementDate, endingBalance));
        });
        logStarted(reconciliation);
        return reconciliation;
    }

    /** Starts reconciling an imported statement, taking its date and ending balance from it. */
    public Reconciliation startReconciliation(BankAccountId bankAccountId, BankStatement statement) {
        Reconciliation reconciliation = change("start reconciliation", saved -> {
            BankAccount bankAccount = bankAccount(bankAccountId);
            return saved.add(reconciliationService.startFromStatement(chart(bankAccount.chartId()), bankAccount,
                    ports.reconciliations().findLatest(bankAccountId), statement));
        });
        logStarted(reconciliation);
        return reconciliation;
    }

    /** Ticks off everything that came from reviewed bank transactions. */
    public List<ReconciliationItem> autoClear(ReconciliationId reconciliationId) {
        List<ReconciliationItem> ticked = changeReconciliation("auto-clear", reconciliationId, (r, bankAccount, ledger) ->
                reconciliationService.autoClear(r, reconciliationService.candidates(ledger, bankAccount, r, reconciledFor(bankAccount)),
                        ports.bankTransactions().findByBankAccount(bankAccount.id(), LocalDate.MIN, r.statementDate())));
        LOG.log(Level.DEBUG, "Auto-cleared {0} item(s) in reconciliation {1}", ticked.size(), reconciliationId.value());
        return ticked;
    }

    /** Corrects the statement date or ending balance of a reconciliation still in progress. */
    public void changeReconciliationStatement(ReconciliationId reconciliationId, LocalDate statementDate,
                                              BigDecimal endingBalance) {
        changeReconciliation("change reconciliation statement", reconciliationId, (r, bankAccount, ledger) -> {
            r.changeStatement(statementDate, endingBalance);
            return r;
        });
        LOG.log(Level.DEBUG, "Reconciliation {0} now through {1}", reconciliationId.value(), statementDate);
    }

    /** Ticks off one entry that shows on the statement. */
    public void clear(ReconciliationId reconciliationId, JournalEntryId entryId) {
        changeReconciliation("clear", reconciliationId, (r, bankAccount, ledger) -> {
            ReconciliationItem item = reconciliationService.candidates(ledger, bankAccount, r, reconciledFor(bankAccount)).stream()
                    .filter(i -> i.entryId().equals(entryId)).findFirst()
                    .orElseThrow(() -> new IllegalArgumentException("Entry " + entryId.value()
                            + " is not on this bank account up to the statement date, or is already reconciled"));
            r.clear(item);
            return item;
        });
        LOG.log(Level.DEBUG, "Cleared entry {0} in reconciliation {1}", entryId.value(), reconciliationId.value());
    }

    public void unclear(ReconciliationId reconciliationId, JournalEntryId entryId) {
        changeReconciliation("unclear", reconciliationId, (r, bankAccount, ledger) -> {
            r.unclear(entryId);
            return r;
        });
        LOG.log(Level.DEBUG, "Uncleared entry {0} in reconciliation {1}", entryId.value(), reconciliationId.value());
    }

    /** Completes the reconciliation; the difference must be zero. */
    public Reconciliation completeReconciliation(ReconciliationId reconciliationId) {
        Reconciliation done = changeReconciliation("complete reconciliation", reconciliationId, (r, bankAccount, ledger) -> {
            reconciliationService.complete(r, ledger, bankAccount, reconciledFor(bankAccount));
            return r;
        });
        LOG.log(Level.DEBUG, "Completed reconciliation {0} of bank account {1} through {2}",
                reconciliationId.value(), done.bankAccountId().value(), done.statementDate());
        return done;
    }

    /** Completes the reconciliation, booking any difference left on {@code adjustmentAccount}. */
    public Optional<JournalEntry> completeReconciliation(ReconciliationId reconciliationId, AccountId adjustmentAccount) {
        Optional<JournalEntry> adjustment = change("complete reconciliation", saved -> {
            Reconciliation r = saved.add(reconciliation(reconciliationId));
            BankAccount bankAccount = bankAccount(r.bankAccountId());
            ChartOfAccounts chart = chart(bankAccount.chartId());
            Optional<JournalEntry> entry = reconciliationService.completeWithAdjustment(chart, r,
                    ledgerFor(chart, bankAccount.accountId()),
                    bankAccount, reconciledFor(bankAccount), adjustmentAccount, ports.rates());
            entry.ifPresent(saved::addFirst);
            return entry;
        });
        LOG.log(Level.DEBUG, "Completed reconciliation {0}{1}", reconciliationId.value(),
                adjustment.map(e -> " with adjustment entry " + e.id().value()).orElse(""));
        return adjustment;
    }

    /** Undoes the bank account's latest completed reconciliation, unlocking its entries. */
    public void undoReconciliation(ReconciliationId reconciliationId, String reason) {
        change("undo reconciliation", saved -> {
            Reconciliation r = saved.add(reconciliation(reconciliationId));
            reconciliationService.undo(r, ports.reconciliations().findLatest(r.bankAccountId()), reason);
            return r;
        });
        LOG.log(Level.DEBUG, "Undid reconciliation {0}", reconciliationId.value());
    }

    // ==== how every change runs

    /** What a use case changed, saved in the order added. */
    private static final class Saved {
        private final List<Aggregate<?, ?>> aggregates = new ArrayList<>();
        private final List<Aggregate<?, ?>> removed = new ArrayList<>();

        /** Not saved, but its recorded events (e.g. a deletion) are published with the change. */
        void removedOne(Aggregate<?, ?> aggregate) {
            removed.add(Objects.requireNonNull(aggregate));
        }

        <A extends Aggregate<?, ?>> A add(A aggregate) {
            if (!aggregates.contains(aggregate)) {
                aggregates.add(Objects.requireNonNull(aggregate));
            }
            return aggregate;
        }

        /** Saved before the rest, e.g. a new entry that a reconciliation points to. */
        <A extends Aggregate<?, ?>> A addFirst(A aggregate) {
            aggregates.remove(aggregate);
            aggregates.addFirst(Objects.requireNonNull(aggregate));
            return aggregate;
        }
    }

    /**
     * Runs one use case in one transaction: {@code work} changes the domain and lists what it
     * changed, which is then saved. Events are taken as each aggregate is saved and published
     * only after the transaction commits.
     */
    private <T> T change(String useCase, Function<Saved, T> work) {
        AtomicReference<T> result = new AtomicReference<>();
        AtomicReference<List<DomainEvent>> committed = new AtomicReference<>(List.of());
        try {
            ports.unitOfWork().inTransaction(() -> {
                // everything starts fresh, so a retried transaction never reuses a first attempt's objects
                Saved saved = new Saved();
                List<DomainEvent> events = new ArrayList<>();
                result.set(work.apply(saved));
                for (Aggregate<?, ?> aggregate : saved.aggregates) {
                    save(aggregate);
                    List<? extends DomainEvent> raised = aggregate.pullEvents();
                    if (aggregate instanceof JournalEntry entry
                            && raised.stream().anyMatch(e -> e instanceof JournalEvent.EntryPosted)) {
                        ports.balances().add(entry.chartId(), DailyTotal.of(entry)); // same transaction as the posting
                        ports.balances().addTagged(entry.chartId(), TaggedTotal.of(entry));
                    }
                    events.addAll(raised);
                }
                saved.removed.forEach(gone -> events.addAll(gone.pullEvents()));
                committed.set(List.copyOf(events));
                List<DomainEvent> toAnnounce = committed.get();
                ports.unitOfWork().afterCommit(() -> announce(useCase, toAnnounce));
            });
        } catch (IllegalArgumentException | IllegalStateException refused) {
            LOG.log(Level.DEBUG, "Refused to {0} for {1}: {2}", useCase, actor, refused.getMessage());
            throw refused;
        } catch (RuntimeException failed) {
            LOG.log(Level.ERROR, "Failed to " + useCase, failed);
            throw failed;
        }
        LOG.log(Level.DEBUG, "{0} by {1}: done, {2} event(s)", useCase, actor, committed.get().size());
        return result.get();
    }

    /**
     * Publishes a committed change's events and hands them to the audit. Runs after the commit, so
     * a failure here cannot undo the change; it is logged, not thrown, since the caller's change
     * did succeed.
     */
    private void announce(String useCase, List<DomainEvent> events) {
        if (events.isEmpty()) {
            return;
        }
        try {
            ports.publisher().publishAll(events);
        } catch (RuntimeException failed) {
            LOG.log(Level.ERROR, "Saved, but could not publish " + events.size() + " event(s) after " + useCase, failed);
        }
        postToAudit(useCase, events);
    }

    /**
     * Stops the audit thread after it has posted everything already handed to it. Call it when
     * the application shuts down (Spring does, for a bean that is {@code AutoCloseable}).
     */
    @Override
    public void close() {
        audit.shutdown();
        try {
            if (!audit.awaitTermination(10, java.util.concurrent.TimeUnit.SECONDS)) {
                LOG.log(Level.WARNING, "The audit sink did not finish within 10 seconds; stopping it");
                audit.shutdownNow();
            }
        } catch (InterruptedException e) {
            audit.shutdownNow();
            Thread.currentThread().interrupt();
        }
    }

    /**
     * Hands the change's events to the audit sink and returns at once. One background thread posts
     * them in commit order; a failure is logged and never reaches the caller or the books.
     */
    private void postToAudit(String useCase, List<DomainEvent> events) {
        if (events.isEmpty()) {
            return;
        }
        AuditRecord change = new AuditRecord(actor, useCase, DomainClock.now(), events);
        if (audit.isShutdown()) {
            LOG.log(Level.WARNING, "The service is closed; {0} event(s) not sent to the audit", events.size());
            return;
        }
        audit.execute(() -> {
            try {
                ports.audit().post(change);
            } catch (RuntimeException e) {
                LOG.log(Level.WARNING, "The audit sink failed for " + events.size() + " event(s)", e);
            }
        });
    }

    private void save(Aggregate<?, ?> aggregate) {
        switch (aggregate) {
            case ChartOfAccounts chart -> ports.charts().save(chart);
            case JournalEntry entry -> ports.entries().save(entry);
            case BankAccount bankAccount -> ports.bankAccounts().save(bankAccount);
            case BankTransaction transaction -> ports.bankTransactions().save(transaction);
            case ImportRule rule -> ports.rules().save(rule);
            case Reconciliation reconciliation -> ports.reconciliations().save(reconciliation);
            default -> throw new IllegalStateException("No repository for " + aggregate.getClass().getSimpleName());
        }
    }

    @FunctionalInterface
    private interface ReviewAction {
        Reviewed apply(ChartOfAccounts chart, BankAccount bankAccount, BankTransaction transaction);
    }

    private Reviewed review(String action, BankTransactionId transactionId, ReviewAction review) {
        Reviewed reviewed = change(action + " bank transaction", saved -> {
            BankTransaction transaction = bankTransaction(transactionId);
            BankAccount bankAccount = bankAccount(transaction.bankAccountId());
            Reviewed done = review.apply(chart(bankAccount.chartId()), bankAccount, transaction);
            saveReviewed(saved, done);
            return done;
        });
        LOG.log(Level.DEBUG, "Bank transaction {0}: {1}, now {2}{3}", transactionId.value(), action,
                reviewed.transaction().status(),
                reviewed.transaction().entryId().map(id -> " (entry " + id.value() + ")").orElse(""));
        return reviewed;
    }

    /** The entries first, then the transaction that points to them. */
    private static void saveReviewed(Saved saved, Reviewed reviewed) {
        reviewed.entries().forEach(saved::add);
        saved.add(reviewed.transaction());
    }

    private void changeRule(String action, ImportRuleId ruleId, java.util.function.Consumer<ImportRule> change) {
        change(action + " rule", saved -> {
            ImportRule rule = saved.add(rule(ruleId));
            change.accept(rule);
            return rule;
        });
        LOG.log(Level.DEBUG, "Import rule {0}: {1}", ruleId.value(), action);
    }

    @FunctionalInterface
    private interface ReconciliationAction<T> {
        T apply(Reconciliation reconciliation, BankAccount bankAccount, Ledger ledger);
    }

    private <T> T changeReconciliation(String useCase, ReconciliationId reconciliationId, ReconciliationAction<T> action) {
        return change(useCase, saved -> {
            Reconciliation reconciliation = saved.add(reconciliation(reconciliationId));
            BankAccount bankAccount = bankAccount(reconciliation.bankAccountId());
            return action.apply(reconciliation, bankAccount, ledgerFor(chart(bankAccount.chartId()), bankAccount.accountId()));
        });
    }

    private void logStarted(Reconciliation reconciliation) {
        LOG.log(Level.DEBUG, "Started reconciliation {0} of bank account {1} through {2}",
                reconciliation.id().value(), reconciliation.bankAccountId().value(), reconciliation.statementDate());
    }

    // ==== loading

    private ChartOfAccounts chart(ChartOfAccountsId id) {
        return ports.charts().findById(Objects.requireNonNull(id, "chartId"))
                .orElseThrow(() -> new IllegalArgumentException("Chart of accounts " + id.value() + " not found"));
    }

    private JournalEntry entry(JournalEntryId id) {
        return ports.entries().findById(Objects.requireNonNull(id, "entryId"))
                .orElseThrow(() -> new IllegalArgumentException("Journal entry " + id.value() + " not found"));
    }

    private BankAccount bankAccount(BankAccountId id) {
        return ports.bankAccounts().findById(Objects.requireNonNull(id, "bankAccountId"))
                .orElseThrow(() -> new IllegalArgumentException("Bank account " + id.value() + " not found"));
    }

    private BankTransaction bankTransaction(BankTransactionId id) {
        return ports.bankTransactions().findById(Objects.requireNonNull(id, "transactionId"))
                .orElseThrow(() -> new IllegalArgumentException("Bank transaction " + id.value() + " not found"));
    }

    private ImportRule rule(ImportRuleId id) {
        return ports.rules().findById(Objects.requireNonNull(id, "ruleId"))
                .orElseThrow(() -> new IllegalArgumentException("Import rule " + id.value() + " not found"));
    }

    private Reconciliation reconciliation(ReconciliationId id) {
        return ports.reconciliations().findById(Objects.requireNonNull(id, "reconciliationId"))
                .orElseThrow(() -> new IllegalArgumentException("Reconciliation " + id.value() + " not found"));
    }

    /** Only the entries touching one account, e.g. a bank account's for reconciling it. */
    private Ledger ledgerFor(ChartOfAccounts chart, AccountId accountId) {
        return new Ledger(chart, ports.entries().findPostedForAccount(chart.id(), accountId, ALL_TIME));
    }

    /** The books' balances at the end of {@code asOf}, from the balance store. */
    private Balances balances(ChartOfAccounts chart, LocalDate asOf) {
        return Balances.of(chart, ports.balances().totalsUpTo(chart.id(), asOf));
    }

    /** The books' entries on or before {@code asOf}, posted or voided. */
    private Ledger ledger(ChartOfAccounts chart, LocalDate asOf) {
        return new Ledger(chart, ports.entries().findPostedUpTo(chart.id(), asOf));
    }

    /** One query: everything the bank account's completed reconciliations cleared. */
    private java.util.Set<JournalEntryId> reconciledFor(BankAccount bankAccount) {
        return ports.reconciliations().findReconciledEntries(bankAccount.id());
    }

    private ReconciledEntries reconciled() {
        return ports.reconciliations()::findCompletedByEntry;
    }

    /**
     * A bank account (a bank detail type: transaction, savings, money market, trust) can't go below zero: refuses an entry
     * that would take one there, on its own day or any day after it (a back-dated payment must not overdraw a later
     * balance). Counted in the account's own currency. Cash on hand, e-wallets and clearing accounts are not held to it.
     * Importing history with no known balance: give the bank its opening balance first (recordOpeningBalances).
     *
     * @throws IllegalStateException if it would
     */
    private void refuseOverdraft(ChartOfAccounts chart, JournalEntry draft) {
        java.util.Map<io.joshuasalcedo.accounting.domain.core.account.AccountId, java.math.BigDecimal> change =
                new java.util.LinkedHashMap<>();
        for (io.joshuasalcedo.accounting.domain.core.journal.JournalLine line : draft.lines()) {
            Account account = chart.find(line.accountId()).orElse(null);
            if (account == null || !(account.detailType() instanceof DetailType.CashAndCashEquivalents cash) || !cash.isBank()) {
                continue;
            }
            java.math.BigDecimal amount = account.currency().equals(chart.baseCurrency()) ? line.amount()
                    : line.foreignAmount().map(f -> f.amount()).orElse(java.math.BigDecimal.ZERO);
            change.merge(line.accountId(), line.side() == Side.DEBIT ? amount : amount.negate(), java.math.BigDecimal::add);
        }
        change.values().removeIf(v -> v.signum() >= 0);
        if (change.isEmpty()) {
            return;
        }
        var totals = ports.balances().totalsUpTo(chart.id(), LocalDate.of(9999, 12, 31));
        for (var moved : change.entrySet()) {
            Account account = chart.find(moved.getKey()).orElseThrow();
            boolean foreign = !account.currency().equals(chart.baseCurrency());
            var byDay = new java.util.TreeMap<LocalDate, java.math.BigDecimal>();
            for (var total : totals) {
                if (total.accountId().equals(moved.getKey())) {
                    byDay.merge(total.date(), foreign ? total.foreignDebit().subtract(total.foreignCredit())
                            : total.debit().subtract(total.credit()), java.math.BigDecimal::add);
                }
            }
            byDay.merge(draft.date(), moved.getValue(), java.math.BigDecimal::add);
            java.math.BigDecimal running = java.math.BigDecimal.ZERO;
            for (var day : byDay.entrySet()) {
                running = running.add(day.getValue());
                if (!day.getKey().isBefore(draft.date()) && running.signum() < 0) {
                    throw new IllegalStateException("Bank account " + account.id().value() + " " + account.name()
                            + " can't go below zero: " + draft.description() + " (" + draft.date() + ") would leave it at "
                            + running.toPlainString() + " " + account.currency().code() + " on " + day.getKey());
                }
            }
        }
    }
}
