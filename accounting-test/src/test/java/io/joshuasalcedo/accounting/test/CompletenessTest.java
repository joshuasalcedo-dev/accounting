package io.joshuasalcedo.accounting.test;

import io.joshuasalcedo.accounting.application.AccountingPorts;
import io.joshuasalcedo.accounting.application.AccountingService;
import io.joshuasalcedo.accounting.application.ReportingService;
import io.joshuasalcedo.accounting.application.dto.AddBankAccountCommand;
import io.joshuasalcedo.accounting.application.dto.Budget;
import io.joshuasalcedo.accounting.application.dto.BusinessSetup;
import io.joshuasalcedo.accounting.application.dto.DepreciationSchedule;
import io.joshuasalcedo.accounting.domain.DomainClock;
import io.joshuasalcedo.accounting.domain.bank.entity.BankAccount;
import io.joshuasalcedo.accounting.domain.bank.reconciliation.Reconciliation;
import io.joshuasalcedo.accounting.domain.bank.review.ImportResult;
import io.joshuasalcedo.accounting.domain.bank.rule.EntryTemplate;
import io.joshuasalcedo.accounting.domain.bank.statement.BankStatement;
import io.joshuasalcedo.accounting.domain.bank.statement.StatementLine;
import io.joshuasalcedo.accounting.domain.core.account.AccountId;
import io.joshuasalcedo.accounting.domain.core.account.ChartOfAccounts;
import io.joshuasalcedo.accounting.domain.core.account.ChartOfAccountsId;
import io.joshuasalcedo.accounting.domain.core.journal.JournalEntry;
import io.joshuasalcedo.accounting.infrastructure.AccountingStorage;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static io.joshuasalcedo.accounting.domain.core.money.FiatCurrency.PHP;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The last gaps: statements for any account kept outside, races at saving, opening balances, depreciation, budgets. */
class CompletenessTest {

    private static final ChartOfAccountsId BOOKS = new ChartOfAccountsId(UUID.fromString("00000000-0000-4000-8000-0000000000dd"));
    private static final LocalDate JAN_1 = LocalDate.of(2026, 1, 1);
    private static final LocalDate JAN_10 = LocalDate.of(2026, 1, 10);
    private static final LocalDate JAN_20 = LocalDate.of(2026, 1, 20);
    private static final LocalDate JAN_31 = LocalDate.of(2026, 1, 31);
    private static final AccountId CASH = new AccountId("10200");
    private static final AccountId PAYMENT_PROCESSOR = new AccountId("12500");
    private static final AccountId ACCUMULATED_DEPRECIATION = new AccountId("15900");
    private static final AccountId CARD = new AccountId("21000");
    private static final AccountId PAYABLE = new AccountId("20000");
    private static final AccountId OPENING_EQUITY = new AccountId("30200");
    private static final AccountId SALES = new AccountId("40000");
    private static final AccountId BANK_CHARGES = new AccountId("60100");
    private static final AccountId RENT = new AccountId("60800");
    private static final AccountId DEPRECIATION = new AccountId("90000");

    private AccountingPorts ports;
    private AccountingService accounting;
    private ReportingService reporting;

    @BeforeEach
    void setUp() {
        ports = AccountingStorage.builder()
                .url("jdbc:h2:mem:complete-" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1", "sa", "")
                .connect();
        accounting = new AccountingService(ports);
        reporting = new ReportingService(ports);
        accounting.setUpBooks(new BusinessSetup(BOOKS, PHP, "general", Set.of()));
    }

    @AfterEach
    void tearDown() {
        accounting.close();
        DomainClock.resetThisThread();
    }

    @Test
    void aPaymentProcessorBalanceTakesStatementsLikeABank() {
        BankAccount stripe = accounting.addBankAccount(BOOKS, new AddBankAccountCommand(PAYMENT_PROCESSOR, "Stripe", null, "Shop", "4242"));

        accounting.importLines(stripe.id(), List.of(new StatementLine(JAN_10, new BigDecimal("990.00"), "CHARGE ch_1", "ch_1")));
        accounting.addTransaction(reporting.reviewQueue(stripe.id()).getFirst().transaction().id(), EntryTemplate.to(SALES));

        assertThat(reporting.balance(BOOKS, PAYMENT_PROCESSOR, JAN_31)).isEqualByComparingTo("990.00");
        assertThatThrownBy(() -> accounting.addBankAccount(BOOKS, new AddBankAccountCommand(RENT, "Rent", null, "Shop", "0000")))
                .hasMessageContaining("an outside party keeps");
    }

    @Test
    void aCardStatementShowsWhatIsOwedAsPositiveAndReconciles() {
        BankAccount card = accounting.addBankAccount(BOOKS, new AddBankAccountCommand(CARD, "BPI Card", null, "Shop", "9999"));
        // what the card company shows: purchases raise what you owe, a payment lowers it
        BankStatement january = new BankStatement("BPI card", PHP, JAN_1, JAN_31, BigDecimal.ZERO, new BigDecimal("700.00"), List.of(
                new StatementLine(JAN_10, new BigDecimal("-1000.00"), "AWS", "c1").withRunningBalance(new BigDecimal("1000.00")),
                new StatementLine(JAN_20, new BigDecimal("300.00"), "PAYMENT THANK YOU", "c2").withRunningBalance(new BigDecimal("700.00"))));

        ImportResult imported = accounting.importStatement(card.id(), january);
        accounting.addTransaction(imported.imported().get(0).id(), EntryTemplate.to(BANK_CHARGES));
        accounting.addTransaction(imported.imported().get(1).id(), EntryTemplate.to(CASH));
        Reconciliation reconciliation = accounting.startReconciliation(card.id(), january);
        accounting.autoClear(reconciliation.id());
        Reconciliation done = accounting.completeReconciliation(reconciliation.id());

        assertThat(imported.hasProblems()).isFalse();
        assertThat(reporting.balance(BOOKS, CARD, JAN_31)).isEqualByComparingTo("700.00"); // owed, on the card's normal side
        assertThat(done.isCompleted()).isTrue();
        assertThat(done.endingBalance()).isEqualByComparingTo("-700.00"); // counted as money in: owing is negative
    }

    @Test
    void anEntrySavedIntoAPeriodClosedMeanwhileIsRefused() {
        ChartOfAccounts before = reporting.chartOfAccounts(BOOKS);
        JournalEntry late = JournalEntry.create(before, JAN_10, "Posted against the books as they were")
                .debit(before.find(RENT).orElseThrow(), BigDecimal.TEN).credit(before.find(CASH).orElseThrow(), BigDecimal.TEN);
        late.post(before); // checked while still open
        accounting.closeBooksThrough(BOOKS, JAN_31); // closed before it is saved

        assertThatThrownBy(() -> ports.entries().save(late)).hasMessageContaining("closed");
        assertThat(reporting.journalEntry(late.id())).isEmpty();
    }

    @Test
    void twoEntriesTakingTheSameReferenceAtOnceAreRefused() {
        ChartOfAccounts chart = reporting.chartOfAccounts(BOOKS);
        JournalEntry first = sale(chart, "INV-7");
        JournalEntry second = sale(chart, "INV-7"); // both passed the check before either was saved

        ports.entries().save(first);

        assertThatThrownBy(() -> ports.entries().save(second)).hasMessageContaining("INV-7 is already used");
    }

    @Test
    void openingBalancesGoAgainstOpeningBalanceEquityOnce() {
        Map<AccountId, BigDecimal> balances = Map.of(CASH, new BigDecimal("50000.00"), PAYABLE, new BigDecimal("12000.00"));

        JournalEntry opening = accounting.recordOpeningBalances(BOOKS, JAN_1, balances);
        JournalEntry again = accounting.recordOpeningBalances(BOOKS, JAN_1, balances);

        assertThat(again.id()).isEqualTo(opening.id());
        assertThat(reporting.balance(BOOKS, CASH, JAN_31)).isEqualByComparingTo("50000.00");
        assertThat(reporting.balance(BOOKS, PAYABLE, JAN_31)).isEqualByComparingTo("12000.00");
        assertThat(reporting.balance(BOOKS, OPENING_EQUITY, JAN_31)).isEqualByComparingTo("38000.00");
        assertThat(reporting.balanceSheet(BOOKS, JAN_31).isBalanced()).isTrue();
    }

    @Test
    void depreciationIsSpreadEvenlyAndExactlyAndBookedOncePerMonth() {
        DepreciationSchedule laptop = DepreciationSchedule.straightLine("laptop", DEPRECIATION, ACCUMULATED_DEPRECIATION,
                new BigDecimal("1000.00"), YearMonth.of(2026, 1), 3);

        accounting.depreciate(BOOKS, laptop, YearMonth.of(2026, 1));
        accounting.depreciate(BOOKS, laptop, YearMonth.of(2026, 1));
        accounting.depreciate(BOOKS, laptop, YearMonth.of(2026, 2));
        accounting.depreciate(BOOKS, laptop, YearMonth.of(2026, 3));

        assertThat(laptop.amountFor(YearMonth.of(2026, 1))).isEqualByComparingTo("333.33");
        assertThat(laptop.amountFor(YearMonth.of(2026, 3))).isEqualByComparingTo("333.34");
        assertThat(accounting.depreciate(BOOKS, laptop, YearMonth.of(2026, 4))).isEmpty();
        assertThat(reporting.balance(BOOKS, ACCUMULATED_DEPRECIATION, LocalDate.of(2026, 3, 31))).isEqualByComparingTo("1000.00");
    }

    @Test
    void aBudgetIsSetAgainstWhatHappened() {
        ChartOfAccounts chart = reporting.chartOfAccounts(BOOKS);
        accounting.postEntry(BOOKS, JournalEntry.create(chart, JAN_10, "Sales")
                .debit(chart.find(CASH).orElseThrow(), new BigDecimal("12000.00")).credit(chart.find(SALES).orElseThrow(), new BigDecimal("12000.00")));
        accounting.postEntry(BOOKS, JournalEntry.create(chart, JAN_10, "Owner puts money in")   // a bank can't go below zero
                .debit(chart.find(CASH).orElseThrow(), new BigDecimal("9000.00"))
                .credit(chart.find(new AccountId("30000")).orElseThrow(), new BigDecimal("9000.00")));
        accounting.postEntry(BOOKS, JournalEntry.create(chart, JAN_10, "Rent")
                .debit(chart.find(RENT).orElseThrow(), new BigDecimal("21000.00")).credit(chart.find(CASH).orElseThrow(), new BigDecimal("21000.00")));

        List<Budget.Line> lines = reporting.budgetComparison(BOOKS, JAN_1, JAN_31, new Budget("January plan",
                Map.of(SALES, new BigDecimal("10000.00"), RENT, new BigDecimal("20000.00"))));

        assertThat(lines).extracting(l -> l.accountId().value()).containsExactly("40000", "60800");
        assertThat(lines.get(0).variance()).isEqualByComparingTo("2000.00");
        assertThat(lines.get(1).variance()).isEqualByComparingTo("1000.00");
    }

    @Test
    void aTestCanSetTheClockForItsOwnThreadOnly() throws InterruptedException {
        Instant fixed = Instant.parse("2030-01-01T00:00:00Z");
        DomainClock.useOnThisThread(Clock.fixed(fixed, ZoneOffset.UTC));
        Instant[] elsewhere = new Instant[1];
        Thread other = new Thread(() -> elsewhere[0] = DomainClock.now());
        other.start();
        other.join();

        assertThat(DomainClock.now()).isEqualTo(fixed);
        assertThat(elsewhere[0]).isNotEqualTo(fixed);
    }

    private static JournalEntry sale(ChartOfAccounts chart, String reference) {
        JournalEntry entry = JournalEntry.create(chart, JAN_10, "Sale " + reference).withReference(reference)
                .debit(chart.find(CASH).orElseThrow(), BigDecimal.TEN).credit(chart.find(SALES).orElseThrow(), BigDecimal.TEN);
        entry.post(chart);
        return entry;
    }
}
