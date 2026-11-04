package io.joshuasalcedo.accounting.test;

import io.joshuasalcedo.accounting.application.AccountingPorts;
import io.joshuasalcedo.accounting.application.AccountingService;
import io.joshuasalcedo.accounting.application.ReportingService;
import io.joshuasalcedo.accounting.application.dto.AddBankAccountCommand;
import io.joshuasalcedo.accounting.application.dto.BusinessSetup;
import io.joshuasalcedo.accounting.domain.DomainEvent;
import io.joshuasalcedo.accounting.domain.bank.entity.BankAccount;
import io.joshuasalcedo.accounting.domain.bank.entity.BankTransaction;
import io.joshuasalcedo.accounting.domain.bank.rule.EntryTemplate;
import io.joshuasalcedo.accounting.domain.bank.rule.ImportRule;
import io.joshuasalcedo.accounting.domain.bank.rule.ImportRuleEvent;
import io.joshuasalcedo.accounting.domain.bank.rule.RuleAction;
import io.joshuasalcedo.accounting.domain.bank.rule.RuleCondition;
import io.joshuasalcedo.accounting.domain.bank.statement.StatementLine;
import io.joshuasalcedo.accounting.domain.core.account.Account;
import io.joshuasalcedo.accounting.domain.core.account.AccountId;
import io.joshuasalcedo.accounting.domain.core.account.ChartOfAccounts;
import io.joshuasalcedo.accounting.domain.core.account.ChartOfAccountsId;
import io.joshuasalcedo.accounting.domain.core.account.DetailType;
import io.joshuasalcedo.accounting.domain.core.journal.JournalEntry;
import io.joshuasalcedo.accounting.domain.core.money.ExchangeRate;
import io.joshuasalcedo.accounting.infrastructure.AccountingStorage;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

import static io.joshuasalcedo.accounting.domain.core.money.FiatCurrency.PHP;
import static io.joshuasalcedo.accounting.domain.core.money.FiatCurrency.USD;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The use cases an application calls, through AccountingService and ReportingService. */
class UseCasesTest {

    private static final ChartOfAccountsId BOOKS = new ChartOfAccountsId(UUID.fromString("00000000-0000-4000-8000-0000000000aa"));
    private static final LocalDate JAN_10 = LocalDate.of(2026, 1, 10);
    private static final LocalDate JAN_31 = LocalDate.of(2026, 1, 31);
    private static final LocalDate MAR_1 = LocalDate.of(2026, 3, 1);
    private static final AccountId CASH = new AccountId("10200");
    private static final AccountId USD_SAVINGS = new AccountId("10300");
    private static final AccountId OWNERS_EQUITY = new AccountId("30000");
    private static final AccountId SALES = new AccountId("40000");
    private static final AccountId BANK_CHARGES = new AccountId("60100");
    private static final AccountId FX = new AccountId("90100");

    private final List<DomainEvent> published = new CopyOnWriteArrayList<>();
    private AccountingService accounting;
    private ReportingService reporting;

    @BeforeEach
    void setUp() {
        AccountingPorts ports = AccountingStorage.builder()
                .url("jdbc:h2:mem:usecases-" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1", "sa", "")
                .publisher(published::add)
                .rates((from, to, date) -> Optional.of(ExchangeRate.of(from, to, date.isBefore(JAN_31) ? "56" : "58", date)))
                .connect();
        accounting = new AccountingService(ports);
        reporting = new ReportingService(ports);
        accounting.setUpBooks(new BusinessSetup(BOOKS, PHP, "general", Set.of(USD)));
    }

    @AfterEach
    void tearDown() {
        accounting.close();
    }

    @Test
    void accountsCanBeAddedWithoutChoosingACode() {
        Account product = accounting.addAccount(BOOKS, "Premium chat package", DetailType.Income.SERVICE_FEE_INCOME);
        Account another = accounting.addAccount(BOOKS, "Custom content", DetailType.Income.SERVICE_FEE_INCOME);
        Account under = accounting.addSubAccount(BOOKS, SALES, "Online sales");
        Account underAgain = accounting.addSubAccount(BOOKS, SALES, "Shop sales");

        assertThat(product.id().value()).isEqualTo("40300"); // after 40200, the general chart's last income account
        assertThat(another.id().value()).isEqualTo("40400");
        assertThat(under.id().value()).isEqualTo("40010");
        assertThat(under.parentId()).contains(SALES);
        assertThat(underAgain.id().value()).isEqualTo("40020");
        assertThat(reporting.chartOfAccounts(BOOKS).find(product.id()).orElseThrow().name()).isEqualTo("Premium chat package");
    }

    @Test
    void onlyANeverUsedAccountCanBeRemoved() {
        Account unused = accounting.addAccount(BOOKS, "Never used", DetailType.Expenses.TRAVEL);
        post(JAN_10, "Owner puts money in", CASH, OWNERS_EQUITY, "10.00");   // a bank can't go below zero
        post(JAN_10, "Fee", BANK_CHARGES, CASH, "10.00");

        accounting.removeAccount(BOOKS, unused.id());

        assertThat(reporting.chartOfAccounts(BOOKS).find(unused.id())).isEmpty();
        assertThatThrownBy(() -> accounting.removeAccount(BOOKS, BANK_CHARGES)).hasMessageContaining("deactivate it instead");
        Account wallet = accounting.addAccount(BOOKS, "GCash", DetailType.CashAndCashEquivalents.E_WALLET);
        accounting.addBankAccount(BOOKS, new AddBankAccountCommand(wallet.id(), "GCash", null, "Me", "0917"));
        assertThatThrownBy(() -> accounting.removeAccount(BOOKS, wallet.id())).hasMessageContaining("bank account");
    }

    @Test
    void anAccountWithLaterPostingsCannotBeDeactivated() {
        post(MAR_1, "Owner puts money in", CASH, OWNERS_EQUITY, "10.00");
        post(MAR_1, "Later fee", BANK_CHARGES, CASH, "10.00");

        assertThatThrownBy(() -> accounting.deactivateAccount(BOOKS, BANK_CHARGES, JAN_31))
                .hasMessageContaining("after " + JAN_31);
    }

    @Test
    void foreignBalancesAreRevaluedAtMonthEnd() {
        ChartOfAccounts chart = reporting.chartOfAccounts(BOOKS);
        accounting.addAccount(BOOKS, Account.create(USD_SAVINGS, DetailType.CashAndCashEquivalents.SAVINGS, "USD Savings", USD));
        chart = reporting.chartOfAccounts(BOOKS);
        accounting.postEntry(BOOKS, JournalEntry.create(chart, JAN_10, "Owner deposits dollars")
                .debit(chart.find(USD_SAVINGS).orElseThrow(), new BigDecimal("1000.00"), ExchangeRate.of(USD, PHP, "56", JAN_10))
                .credit(chart.find(OWNERS_EQUITY).orElseThrow(), new BigDecimal("56000.00")));

        JournalEntry revaluation = accounting.revalueForeignCurrency(BOOKS, JAN_31, FX).orElseThrow();

        assertThat(revaluation.status()).isEqualTo(JournalEntry.Status.POSTED);
        assertThat(reporting.balance(BOOKS, USD_SAVINGS, JAN_31)).isEqualByComparingTo("58000.00");
        assertThat(reporting.foreignBalance(BOOKS, USD_SAVINGS, JAN_31)).isEqualByComparingTo("1000.00");
        assertThat(reporting.incomeStatement(BOOKS, JAN_10, JAN_31).netIncome()).isEqualByComparingTo("2000.00");
        assertThat(accounting.revalueForeignCurrency(BOOKS, JAN_31, FX)).isEmpty(); // nothing moved since
    }

    @Test
    void anEntryABankTransactionPointsToIsReopenedNotVoided() {
        BankAccount bdo = accounting.addBankAccount(BOOKS, new AddBankAccountCommand(CASH, "BDO", null, "Me", "1234"));
        accounting.importLines(bdo.id(), List.of(new StatementLine(JAN_10, new BigDecimal("-25.00"), "SERVICE FEE", "R-1")));
        BankTransaction fee = reporting.reviewQueue(bdo.id()).getFirst().transaction();
        JournalEntry entry = accounting.addTransaction(fee.id(), EntryTemplate.to(BANK_CHARGES)).entry().orElseThrow();

        assertThatThrownBy(() -> accounting.voidEntry(BOOKS, entry.id(), JAN_31, "Wrong"))
                .hasMessageContaining("reopen that transaction instead");
        accounting.reopenTransaction(fee.id(), JAN_31, "Wrong account");
        assertThat(reporting.reviewQueue(bdo.id())).hasSize(1);
    }

    @Test
    void rulesAreListedInTheOrderTheyRunAndADeletedRuleIsAnnounced() {
        ImportRule late = rule("Late", 20);
        ImportRule early = rule("Early", 5);

        assertThat(reporting.rules(BOOKS)).extracting(ImportRule::name).containsExactly("Early", "Late");

        accounting.deleteRule(late.id());

        assertThat(reporting.rule(late.id())).isEmpty();
        assertThat(published).anySatisfy(e -> assertThat(e).isInstanceOfSatisfying(ImportRuleEvent.ImportRuleDeleted.class,
                d -> assertThat(d.id()).isEqualTo(late.id())));
        assertThat(reporting.rule(early.id())).isPresent();
    }

    @Test
    void theJournalCanBeListedAndSearchedByReference() {
        ChartOfAccounts chart = reporting.chartOfAccounts(BOOKS);
        accounting.postEntry(BOOKS, JournalEntry.create(chart, JAN_10, "Invoice paid").withReference("INV-0001")
                .debit(chart.find(CASH).orElseThrow(), BigDecimal.TEN).credit(chart.find(SALES).orElseThrow(), BigDecimal.TEN));
        post(MAR_1, "Later", BANK_CHARGES, CASH, "1.00");

        assertThat(reporting.journal(BOOKS, JAN_10, JAN_31)).extracting(JournalEntry::description).containsExactly("Invoice paid");
        assertThat(reporting.entriesByReference(BOOKS, "INV-0001")).hasSize(1);
        assertThat(reporting.industries()).isNotEmpty();
    }

    @Test
    void tooLongTextIsRefusedOrCutBeforeItReachesTheDatabase() {
        ChartOfAccounts chart = reporting.chartOfAccounts(BOOKS);
        JournalEntry longOne = JournalEntry.create(chart, JAN_10, "x".repeat(JournalEntry.MAX_DESCRIPTION_LENGTH))
                .debit(chart.find(CASH).orElseThrow(), BigDecimal.TEN).credit(chart.find(SALES).orElseThrow(), BigDecimal.TEN);
        accounting.postEntry(BOOKS, longOne);

        JournalEntry reversal = accounting.voidEntry(BOOKS, longOne.id(), JAN_31, "a reason that makes it longer");

        assertThat(reversal.description()).hasSize(JournalEntry.MAX_DESCRIPTION_LENGTH).endsWith("…");
        assertThatThrownBy(() -> JournalEntry.create(chart, JAN_10, "x".repeat(JournalEntry.MAX_DESCRIPTION_LENGTH + 1)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    // ---- helpers

    private ImportRule rule(String name, int priority) {
        return accounting.createRule(BOOKS, new ImportRule.Definition(name, Set.of(), ImportRule.Direction.BOTH,
                ImportRule.MatchMode.ALL, List.of(new RuleCondition.DescriptionContains(name.toLowerCase())),
                RuleAction.Categorize.to(BANK_CHARGES), false), priority);
    }

    private void post(LocalDate date, String description, AccountId debit, AccountId credit, String amount) {
        ChartOfAccounts chart = reporting.chartOfAccounts(BOOKS);
        accounting.postEntry(BOOKS, JournalEntry.create(chart, date, description)
                .debit(chart.find(debit).orElseThrow(), new BigDecimal(amount))
                .credit(chart.find(credit).orElseThrow(), new BigDecimal(amount)));
    }
}
