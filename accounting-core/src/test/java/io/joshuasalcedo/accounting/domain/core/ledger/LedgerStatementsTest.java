package io.joshuasalcedo.accounting.domain.core.ledger;

import io.joshuasalcedo.accounting.domain.core.account.Account;
import io.joshuasalcedo.accounting.domain.core.account.AccountId;
import io.joshuasalcedo.accounting.domain.core.account.ChartOfAccounts;
import io.joshuasalcedo.accounting.domain.TestCharts;
import io.joshuasalcedo.accounting.domain.core.account.DetailType;
import io.joshuasalcedo.accounting.domain.core.journal.JournalEntry;
import io.joshuasalcedo.accounting.domain.core.money.ExchangeRate;
import io.joshuasalcedo.accounting.domain.core.money.ExchangeRates;
import io.joshuasalcedo.accounting.domain.core.report.CashFlowStatement;
import io.joshuasalcedo.accounting.domain.core.report.CashFlowStatement.Activity;
import io.joshuasalcedo.accounting.domain.core.report.ChangesInEquity;
import io.joshuasalcedo.accounting.domain.core.service.YearEndService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static io.joshuasalcedo.accounting.domain.core.money.FiatCurrency.PHP;
import static io.joshuasalcedo.accounting.domain.core.money.FiatCurrency.USD;
import static org.assertj.core.api.Assertions.assertThat;

/** The cash flow statement and changes in equity, built from the ledger. */
class LedgerStatementsTest {

    private static final LocalDate JAN_1 = LocalDate.of(2026, 1, 1);
    private static final LocalDate MAR_1 = LocalDate.of(2026, 3, 1);
    private static final LocalDate JUN_1 = LocalDate.of(2026, 6, 1);
    private static final LocalDate DEC_31 = LocalDate.of(2026, 12, 31);
    private static final LocalDate NEXT_YEAR = LocalDate.of(2027, 1, 1);
    private static final LocalDate NEXT_YEAR_END = LocalDate.of(2027, 12, 31);
    private static final AccountId CASH = new AccountId("10200");
    private static final AccountId USD_SAVINGS = new AccountId("10300");
    private static final AccountId RECEIVABLE = new AccountId("11000");
    private static final AccountId EQUIPMENT = new AccountId("15100");
    private static final AccountId ACCUMULATED_DEPRECIATION = new AccountId("15900");
    private static final AccountId PAYABLE = new AccountId("20000");
    private static final AccountId LOAN = new AccountId("22600");
    private static final AccountId OWNERS_EQUITY = new AccountId("30000");
    private static final AccountId DRAWINGS = new AccountId("30100");
    private static final AccountId OPENING_BALANCE_EQUITY = new AccountId("30200");
    private static final AccountId RETAINED_EARNINGS = new AccountId("30300");
    private static final AccountId SALES = new AccountId("40000");
    private static final AccountId RENT = new AccountId("60800");
    private static final AccountId DEPRECIATION = new AccountId("90000");
    private static final AccountId FX_GAIN_OR_LOSS = new AccountId("90100");

    private final List<JournalEntry> books = new ArrayList<>();
    private ChartOfAccounts chart;

    @BeforeEach
    void setUp() {
        chart = TestCharts.general(PHP);
        book(JAN_1, "Owner invests", CASH, OWNERS_EQUITY, "100000");
        book(JAN_1, "Equipment", EQUIPMENT, CASH, "40000");
        book(MAR_1, "Sales on credit", RECEIVABLE, SALES, "30000");
        book(JUN_1, "Customer pays", CASH, RECEIVABLE, "20000");
        book(JUN_1, "Rent bill", RENT, PAYABLE, "5000");
        book(DEC_31, "Depreciation", DEPRECIATION, ACCUMULATED_DEPRECIATION, "4000");
        book(JUN_1, "Bank loan", CASH, LOAN, "25000");
        book(JUN_1, "Owner takes cash", DRAWINGS, CASH, "3000");
    }

    @Test
    void cashFlowExplainsTheChangeInCash() {
        CashFlowStatement cashFlow = ledger().cashFlowStatement(JAN_1, DEC_31);

        assertThat(cashFlow.openingCash()).isEqualByComparingTo("0");
        assertThat(cashFlow.items(Activity.OPERATING)).extracting(CashFlowStatement.Item::label).containsExactly(
                "Net income", "Increase in Accounts receivable", "Accumulated depreciation (added back)",
                "Increase in Accounts payable");
        assertThat(cashFlow.net(Activity.OPERATING)).isEqualByComparingTo("20000"); // 21,000 - 10,000 + 4,000 + 5,000
        assertThat(cashFlow.net(Activity.INVESTING)).isEqualByComparingTo("-40000");
        assertThat(cashFlow.net(Activity.FINANCING)).isEqualByComparingTo("122000"); // loan, owner in, owner out
        assertThat(cashFlow.closingCash()).isEqualByComparingTo(ledger().cash(DEC_31)).isEqualByComparingTo("102000");
    }

    @Test
    void changesInEquityAgreeWithTheBalanceSheet() {
        ChangesInEquity equity = ledger().changesInEquity(JAN_1, DEC_31);

        assertThat(equity.openingEquity()).isEqualByComparingTo("0");
        assertThat(equity.netIncome()).isEqualByComparingTo("21000");
        assertThat(equity.contributions()).isEqualByComparingTo("100000");
        assertThat(equity.distributions()).isEqualByComparingTo("3000");
        assertThat(equity.otherChanges()).isEqualByComparingTo("0");
        assertThat(equity.closingEquity()).isEqualByComparingTo(ledger().balanceSheet(DEC_31).totalEquity())
                .isEqualByComparingTo("118000");
    }

    @Test
    void closingTheYearChangesNeitherStatement() {
        CashFlowStatement before = ledger().cashFlowStatement(JAN_1, DEC_31);
        books.add(new YearEndService().closeYear(chart, ledger(), DEC_31, RETAINED_EARNINGS).closingEntry().orElseThrow());

        assertThat(ledger().cashFlowStatement(JAN_1, DEC_31).items()).isEqualTo(before.items());
        assertThat(ledger().changesInEquity(JAN_1, DEC_31).closingEquity()).isEqualByComparingTo("118000");
        assertThat(ledger().changesInEquity(NEXT_YEAR, NEXT_YEAR_END).openingEquity()).isEqualByComparingTo("118000");
        assertThat(ledger().cashFlowStatement(NEXT_YEAR, NEXT_YEAR_END).openingCash()).isEqualByComparingTo("102000");
    }

    @Test
    void openingBalancesAreOtherChangesInEquity() {
        book(JUN_1, "Opening balance of an old account", CASH, OPENING_BALANCE_EQUITY, "7000");

        ChangesInEquity equity = ledger().changesInEquity(JAN_1, DEC_31);

        assertThat(equity.otherChanges()).isEqualByComparingTo("7000");
        assertThat(equity.closingEquity()).isEqualByComparingTo(ledger().balanceSheet(DEC_31).totalEquity());
    }

    @Test
    void revaluingForeignCashShowsAsAnExchangeEffect() {
        chart.enableCurrency(USD);
        chart.add(Account.create(USD_SAVINGS, DetailType.CashAndCashEquivalents.SAVINGS, "USD Savings", USD));
        JournalEntry deposit = JournalEntry.create(chart, JUN_1, "Owner deposits dollars")
                .debit(account(USD_SAVINGS), new BigDecimal("1000.00"), ExchangeRate.of(USD, PHP, "56", JUN_1))
                .credit(account(OWNERS_EQUITY), new BigDecimal("56000.00"));
        deposit.post(chart);
        books.add(deposit);
        ExchangeRates yearEndRate = (from, to, date) -> Optional.of(ExchangeRate.of(from, to, "58", date));
        JournalEntry revaluation = ForeignExchangeRevaluation.draft(ledger(), DEC_31, yearEndRate, account(FX_GAIN_OR_LOSS))
                .orElseThrow();
        revaluation.post(chart);
        books.add(revaluation);

        CashFlowStatement cashFlow = ledger().cashFlowStatement(JAN_1, DEC_31);

        assertThat(cashFlow.net(Activity.EXCHANGE_DIFFERENCES)).isEqualByComparingTo("2000");
        assertThat(cashFlow.net(Activity.OPERATING)).isEqualByComparingTo("20000"); // the 2,000 gain is not operating cash
        assertThat(cashFlow.closingCash()).isEqualByComparingTo(ledger().cash(DEC_31)).isEqualByComparingTo("160000");
        assertThat(cashFlow.lines()).anySatisfy(line -> assertThat(line.label()).isEqualTo("Effect of exchange rate changes on cash"));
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
