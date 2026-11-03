package io.joshuasalcedo.accounting.test;

import io.joshuasalcedo.accounting.application.AccountingPorts;
import io.joshuasalcedo.accounting.application.AccountingService;
import io.joshuasalcedo.accounting.application.ReportingService;
import io.joshuasalcedo.accounting.application.dto.AddBankAccountCommand;
import io.joshuasalcedo.accounting.application.dto.BusinessProperty;
import io.joshuasalcedo.accounting.domain.DomainEvent;
import io.joshuasalcedo.accounting.domain.bank.entity.BankAccount;
import io.joshuasalcedo.accounting.domain.bank.entity.BankTransaction;
import io.joshuasalcedo.accounting.domain.bank.reconciliation.Reconciliation;
import io.joshuasalcedo.accounting.domain.bank.review.ImportResult;
import io.joshuasalcedo.accounting.domain.bank.rule.AutoAcceptPolicy;
import io.joshuasalcedo.accounting.domain.bank.rule.AutoAddScope;
import io.joshuasalcedo.accounting.domain.bank.rule.EntryTemplate;
import io.joshuasalcedo.accounting.domain.bank.rule.ImportRule;
import io.joshuasalcedo.accounting.domain.bank.rule.RuleAction;
import io.joshuasalcedo.accounting.domain.bank.rule.RuleCondition;
import io.joshuasalcedo.accounting.domain.bank.statement.BankStatement;
import io.joshuasalcedo.accounting.domain.bank.statement.StatementLine;
import io.joshuasalcedo.accounting.domain.core.account.Account;
import io.joshuasalcedo.accounting.domain.core.account.AccountId;
import io.joshuasalcedo.accounting.domain.core.account.ChartOfAccounts;
import io.joshuasalcedo.accounting.domain.core.account.DetailType;
import io.joshuasalcedo.accounting.domain.core.journal.JournalEntry;
import io.joshuasalcedo.accounting.domain.core.money.CryptoCoin;
import io.joshuasalcedo.accounting.domain.core.money.ExchangeRate;
import io.joshuasalcedo.accounting.domain.core.money.ExchangeRates;
import io.joshuasalcedo.accounting.infrastructure.AccountingStorageException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static io.joshuasalcedo.accounting.domain.core.money.FiatCurrency.PHP;
import static io.joshuasalcedo.accounting.domain.core.money.FiatCurrency.USD;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The built-in SQL storage, used the way an application uses it: through the services, on an H2
 * database in memory. Everything saved must come back the same.
 */
class StorageTest {

    private static final LocalDate OCT_1 = LocalDate.of(2026, 10, 1);
    private static final LocalDate OCT_15 = LocalDate.of(2026, 10, 15);
    private static final LocalDate OCT_31 = LocalDate.of(2026, 10, 31);
    private static final AccountId CASH_IN_BANK = new AccountId("10200");
    private static final AccountId USD_SAVINGS = new AccountId("10300");
    private static final AccountId OWNERS_EQUITY = new AccountId("30000");
    private static final AccountId SALES = new AccountId("40000");
    private static final AccountId BANK_CHARGES = new AccountId("60100");
    private static final ExchangeRates USD_AT_56 = (from, to, date) -> Optional.of(ExchangeRate.of(from, to, "56", date));

    private final List<DomainEvent> published = new ArrayList<>();
    private AccountingPorts ports;
    private AccountingService accounting;
    private ReportingService reporting;
    private ChartOfAccounts chart;
    private BankAccount bdo;

    @BeforeEach
    void setUp() {
        ports = Databases.connect(Databases.h2(), published::add, USD_AT_56);
        accounting = new AccountingService(ports);
        reporting = new ReportingService(ports);
        chart = accounting.createChartOfAccounts(new BusinessProperty(PHP,
                accounting.industries().stream().filter(i -> i.code().equals("retail")).findFirst().orElseThrow(), true));
        bdo = accounting.addBankAccount(chart.id(), new AddBankAccountCommand(CASH_IN_BANK, "BDO", "Makati", "Joshua Salcedo", "1234"));
    }

    @Test
    void aChartComesBackWithEveryAccountAndCurrency() {
        accounting.enableCurrency(chart.id(), USD);
        accounting.enableCurrency(chart.id(), CryptoCoin.USDT_ETHEREUM);
        accounting.addAccount(chart.id(), Account.create(USD_SAVINGS, DetailType.CashAndCashEquivalents.SAVINGS, "USD Savings", USD));
        accounting.closeBooksThrough(chart.id(), LocalDate.of(2026, 9, 30));

        ChartOfAccounts loaded = reporting.chartOfAccounts(chart.id());

        assertThat(loaded.accounts()).hasSize(chart.accounts().size() + 1);
        assertThat(loaded.currencies()).containsExactly(PHP, USD, CryptoCoin.USDT_ETHEREUM);
        assertThat(loaded.find(USD_SAVINGS).orElseThrow().currency()).isEqualTo(USD);
        assertThat(loaded.closedThrough()).contains(LocalDate.of(2026, 9, 30));
        assertThat(loaded.version()).isEqualTo(5);
        assertThat(published).isNotEmpty();
    }

    @Test
    void aBankMonthGoesThroughEndToEnd() {
        accounting.createRule(chart.id(), new ImportRule.Definition("Bank fees", Set.of(bdo.id()), ImportRule.Direction.BOTH,
                ImportRule.MatchMode.ALL, List.of(new RuleCondition.DescriptionContains("fee")),
                RuleAction.Categorize.to(BANK_CHARGES), true), 10);
        BankStatement october = statement(
                line(OCT_1, "50000.00", "OWNER CAPITAL", "R1", "50000.00"),
                line(OCT_15, "-50.00", "SERVICE FEE", "R2", "49950.00"),
                line(OCT_15, "15000.00", "PAYOUT", "R3", "64950.00"));

        ImportResult first = accounting.importStatement(bdo.id(), october);
        ImportResult again = accounting.importStatement(bdo.id(), october);
        var auto = accounting.autoReview(bdo.id(), AutoAcceptPolicy.atLeast("0.9"), AutoAddScope.DEFAULT);
        List<BankTransaction> waiting = reporting.reviewQueue(bdo.id()).stream().map(i -> i.transaction()).toList();
        accounting.addTransaction(waiting.get(0).id(), EntryTemplate.to(OWNERS_EQUITY));
        accounting.addTransaction(waiting.get(1).id(), EntryTemplate.to(SALES));

        Reconciliation reconciliation = accounting.startReconciliation(bdo.id(), october);
        accounting.autoClear(reconciliation.id());
        Reconciliation done = accounting.completeReconciliation(reconciliation.id());

        assertThat(first.imported()).hasSize(3);
        assertThat(again.imported()).isEmpty();
        assertThat(again.skipped()).hasSize(3);
        assertThat(auto).filteredOn(r -> !r.waitsForReview()).hasSize(1);
        assertThat(done.isCompleted()).isTrue();
        assertThat(reporting.latestReconciliation(bdo.id()).orElseThrow().clearedEntries()).hasSize(3);
        assertThat(reporting.balance(chart.id(), CASH_IN_BANK, OCT_31)).isEqualByComparingTo("64950");
        assertThat(reporting.trialBalance(chart.id(), OCT_31).isBalanced()).isTrue();
        assertThat(reporting.balanceSheet(chart.id(), OCT_31).isBalanced()).isTrue();

        BankTransaction fee = reporting.bankTransactions(bdo.id(), OCT_1, OCT_31).stream()
                .filter(t -> t.description().equals("SERVICE FEE")).findFirst().orElseThrow();
        assertThatThrownBy(() -> accounting.reopenTransaction(fee.id(), OCT_31, "Wrong"))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("reconciled");
    }

    @Test
    void aForeignEntryComesBackWithItsRate() {
        accounting.enableCurrency(chart.id(), USD);
        accounting.addAccount(chart.id(), Account.create(USD_SAVINGS, DetailType.CashAndCashEquivalents.SAVINGS, "USD Savings", USD));
        ChartOfAccounts current = reporting.chartOfAccounts(chart.id());
        JournalEntry deposit = JournalEntry.create(current, OCT_15, "Owner deposits dollars").withReference("DEP-1")
                .debit(current.find(USD_SAVINGS).orElseThrow(), new BigDecimal("1000.00"), ExchangeRate.of(USD, PHP, "56.2035", OCT_15))
                .credit(current.find(OWNERS_EQUITY).orElseThrow(), new BigDecimal("56203.50"));

        accounting.postEntry(chart.id(), deposit);
        JournalEntry loaded = reporting.journalEntry(deposit.id()).orElseThrow();

        assertThat(loaded.snapshot()).usingRecursiveComparison()
                .withComparatorForType(BigDecimal::compareTo, BigDecimal.class)
                .ignoringFields("version")
                .isEqualTo(deposit.snapshot());
        assertThat(reporting.foreignBalance(chart.id(), USD_SAVINGS, OCT_31)).isEqualByComparingTo("1000");
    }

    @Test
    void aStaleCopyCannotOverwriteANewerOne() {
        ChartOfAccounts first = ports.charts().findById(chart.id()).orElseThrow();
        ChartOfAccounts second = ports.charts().findById(chart.id()).orElseThrow();
        first.rename(SALES, "Shop sales");
        second.rename(SALES, "Online sales");

        ports.charts().save(first);

        assertThatThrownBy(() -> ports.charts().save(second))
                .isInstanceOfSatisfying(AccountingStorageException.class, e -> assertThat(e.isConflict()).isTrue());
        assertThat(reporting.chartOfAccounts(chart.id()).find(SALES).orElseThrow().name()).isEqualTo("Shop sales");
    }

    @Test
    void aFailedChangeSavesNothing() {
        ChartOfAccounts current = reporting.chartOfAccounts(chart.id());
        JournalEntry unbalanced = JournalEntry.create(current, OCT_15, "Oops")
                .debit(current.find(BANK_CHARGES).orElseThrow(), BigDecimal.TEN)
                .credit(current.find(SALES).orElseThrow(), BigDecimal.ONE);

        assertThatThrownBy(() -> accounting.postEntry(chart.id(), unbalanced)).isInstanceOf(IllegalStateException.class);

        assertThat(reporting.journalEntry(unbalanced.id())).isEmpty();
    }

    // ---- helpers

    private static StatementLine line(LocalDate date, String amount, String description, String reference, String balance) {
        return new StatementLine(date, new BigDecimal(amount), description, reference).withRunningBalance(new BigDecimal(balance));
    }

    private static BankStatement statement(StatementLine... lines) {
        return new BankStatement("test", PHP, OCT_1, OCT_31, BigDecimal.ZERO,
                lines[lines.length - 1].balanceAfter().orElseThrow(), List.of(lines));
    }
}
