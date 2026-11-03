package io.joshuasalcedo.accounting.domain.core.service;

import io.joshuasalcedo.accounting.domain.core.account.Account;
import io.joshuasalcedo.accounting.domain.core.account.AccountId;
import io.joshuasalcedo.accounting.domain.core.account.ChartOfAccounts;
import io.joshuasalcedo.accounting.domain.TestCharts;
import io.joshuasalcedo.accounting.domain.core.account.DetailType;
import io.joshuasalcedo.accounting.domain.core.journal.JournalEntry;
import io.joshuasalcedo.accounting.domain.core.ledger.Ledger;
import io.joshuasalcedo.accounting.domain.core.money.ExchangeRate;
import io.joshuasalcedo.accounting.domain.core.report.BalanceSheet;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import static io.joshuasalcedo.accounting.domain.core.money.FiatCurrency.PHP;
import static io.joshuasalcedo.accounting.domain.core.money.FiatCurrency.USD;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class YearEndServiceTest {

    private static final LocalDate JAN_5_2025 = LocalDate.of(2025, 1, 5);
    private static final LocalDate JUN_30_2025 = LocalDate.of(2025, 6, 30);
    private static final LocalDate DEC_31_2025 = LocalDate.of(2025, 12, 31);
    private static final LocalDate MAR_1_2026 = LocalDate.of(2026, 3, 1);
    private static final LocalDate DEC_31_2026 = LocalDate.of(2026, 12, 31);
    private static final LocalDate YEAR_2025 = LocalDate.of(2025, 1, 1);
    private static final AccountId CASH = new AccountId("10200");
    private static final AccountId OWNERS_EQUITY = new AccountId("30000");
    private static final AccountId RETAINED_EARNINGS = new AccountId("30300");
    private static final AccountId SALES = new AccountId("40000");
    private static final AccountId RENT = new AccountId("60800");
    private static final AccountId EXPORT_SALES = new AccountId("40500");

    private final YearEndService yearEnd = new YearEndService();
    private final List<JournalEntry> books = new ArrayList<>();
    private ChartOfAccounts chart;

    @BeforeEach
    void setUp() {
        chart = TestCharts.general(PHP);
        book(JAN_5_2025, "Owner invests", CASH, OWNERS_EQUITY, "100000");
        book(JUN_30_2025, "Sales", CASH, SALES, "50000");
        book(JUN_30_2025, "Rent", RENT, CASH, "20000");
    }

    @Test
    void closingMovesTheYearsResultIntoRetainedEarningsAndLocksTheYear() {
        YearEndService.YearClosed closed = yearEnd.closeYear(chart, ledger(), DEC_31_2025, RETAINED_EARNINGS);
        JournalEntry closing = closed.closingEntry().orElseThrow();
        books.add(closing);
        Ledger ledger = ledger();

        assertThat(closing.kind()).isEqualTo(JournalEntry.Kind.CLOSING);
        assertThat(closing.status()).isEqualTo(JournalEntry.Status.POSTED);
        assertThat(ledger.balance(SALES, DEC_31_2025)).isEqualByComparingTo("0");
        assertThat(ledger.balance(RENT, DEC_31_2025)).isEqualByComparingTo("0");
        assertThat(ledger.balance(RETAINED_EARNINGS, DEC_31_2025)).isEqualByComparingTo("30000");
        assertThat(ledger.incomeStatement(YEAR_2025, DEC_31_2025).netIncome()).isEqualByComparingTo("30000");

        BalanceSheet sheet = ledger.balanceSheet(DEC_31_2025);
        assertThat(sheet.currentEarnings()).isEqualByComparingTo("0");
        assertThat(sheet.isBalanced()).isTrue();
        assertThat(chart.isClosed(DEC_31_2025)).isTrue();
        assertThatThrownBy(() -> book(JUN_30_2025, "Late sale", CASH, SALES, "1"))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("closed");
    }

    @Test
    void theNextYearStartsAtZero() {
        books.add(yearEnd.closeYear(chart, ledger(), DEC_31_2025, RETAINED_EARNINGS).closingEntry().orElseThrow());
        book(MAR_1_2026, "Sales", CASH, SALES, "10000");

        Ledger ledger = ledger();
        assertThat(ledger.incomeStatement(DEC_31_2025.plusDays(1), DEC_31_2026).netIncome()).isEqualByComparingTo("10000");
        BalanceSheet sheet = ledger.balanceSheet(DEC_31_2026);
        assertThat(sheet.currentEarnings()).isEqualByComparingTo("10000");
        assertThat(sheet.isBalanced()).isTrue();
    }

    @Test
    void aYearIsClosedOnce() {
        yearEnd.closeYear(chart, ledger(), DEC_31_2025, RETAINED_EARNINGS);

        assertThatThrownBy(() -> yearEnd.closeYear(chart, ledger(), DEC_31_2025, RETAINED_EARNINGS))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("already closed");
    }

    @Test
    void reopeningAYearBringsItsBalancesBack() {
        JournalEntry closing = yearEnd.closeYear(chart, ledger(), DEC_31_2025, RETAINED_EARNINGS).closingEntry().orElseThrow();
        books.add(closing);

        YearEndService.YearReopened reopened = yearEnd.reopenYear(chart, DEC_31_2025, closing, null, "Missed a bill");
        books.add(reopened.entries().get(1));

        assertThat(closing.status()).isEqualTo(JournalEntry.Status.VOIDED);
        assertThat(chart.closedThrough()).isEmpty();
        assertThat(ledger().balance(SALES, DEC_31_2025)).isEqualByComparingTo("50000");
        assertThat(ledger().balance(RETAINED_EARNINGS, DEC_31_2025)).isEqualByComparingTo("0");
        assertThat(ledger().incomeStatement(YEAR_2025, DEC_31_2025).netIncome()).isEqualByComparingTo("30000");

        book(JUN_30_2025, "Missed bill", RENT, CASH, "1000");
        books.add(yearEnd.closeYear(chart, ledger(), DEC_31_2025, RETAINED_EARNINGS).closingEntry().orElseThrow());
        assertThat(ledger().balance(RETAINED_EARNINGS, DEC_31_2025)).isEqualByComparingTo("29000");
    }

    @Test
    void aLossTakesFromRetainedEarnings() {
        book(JUN_30_2025, "Big rent", RENT, CASH, "45000");

        books.add(yearEnd.closeYear(chart, ledger(), DEC_31_2025, RETAINED_EARNINGS).closingEntry().orElseThrow());

        assertThat(ledger().balance(RETAINED_EARNINGS, DEC_31_2025)).isEqualByComparingTo("-15000");
    }

    @Test
    void aForeignIncomeAccountIsEmptiedInBothCurrencies() {
        chart.enableCurrency(USD);
        chart.add(Account.create(EXPORT_SALES, DetailType.Income.SALES_OF_PRODUCT_INCOME, "Export sales", USD));
        JournalEntry export = JournalEntry.create(chart, JUN_30_2025, "Export sale")
                .debit(account(CASH), new BigDecimal("5620.35"))
                .credit(account(EXPORT_SALES), new BigDecimal("100.00"), ExchangeRate.of(USD, PHP, "56.2035", JUN_30_2025));
        export.post(chart);
        books.add(export);

        books.add(yearEnd.closeYear(chart, ledger(), DEC_31_2025, RETAINED_EARNINGS).closingEntry().orElseThrow());

        assertThat(ledger().balance(EXPORT_SALES, DEC_31_2025)).isEqualByComparingTo("0");
        assertThat(ledger().foreignBalance(EXPORT_SALES, DEC_31_2025)).isEqualByComparingTo("0");
        assertThat(ledger().balance(RETAINED_EARNINGS, DEC_31_2025)).isEqualByComparingTo("35620.35");
    }

    @Test
    void anEmptyYearIsStillClosed() {
        books.clear();

        YearEndService.YearClosed closed = yearEnd.closeYear(chart, ledger(), DEC_31_2025, RETAINED_EARNINGS);

        assertThat(closed.closingEntry()).isEmpty();
        assertThat(chart.isClosed(DEC_31_2025)).isTrue();
    }

    @Test
    void theResultGoesToAnEquityAccount() {
        assertThatThrownBy(() -> yearEnd.closeYear(chart, ledger(), DEC_31_2025, SALES))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("closed into equity");
        assertThatThrownBy(() -> yearEnd.closeYear(chart, ledger(), DEC_31_2025, new AccountId("30100")))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("cannot hold retained earnings");
        assertThat(chart.closedThrough()).isEmpty();
    }

    @Test
    void closingLinesOnlyGoOnClosingEntries() {
        JournalEntry ordinary = JournalEntry.create(chart, JUN_30_2025, "Not a closing");

        assertThatThrownBy(() -> ordinary.closeOut(account(SALES), io.joshuasalcedo.accounting.domain.Side.DEBIT, BigDecimal.TEN, null))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void aStoredClosingEntryKeepsItsKind() {
        JournalEntry closing = yearEnd.closeYear(chart, ledger(), DEC_31_2025, RETAINED_EARNINGS).closingEntry().orElseThrow();

        assertThat(JournalEntry.restore(closing.snapshot()).kind()).isEqualTo(JournalEntry.Kind.CLOSING);
    }

    // ---- helpers

    private void book(LocalDate date, String description, AccountId debit, AccountId credit, String amount) {
        JournalEntry entry = JournalEntry.create(chart, date, description)
                .debit(account(debit), new BigDecimal(amount))
                .credit(account(credit), new BigDecimal(amount));
        entry.post(chart);
        books.add(entry);
    }

    private Ledger ledger() {
        return new Ledger(chart, books);
    }

    private Account account(AccountId id) {
        return chart.find(id).orElseThrow();
    }
}
