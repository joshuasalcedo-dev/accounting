package io.joshuasalcedo.accounting.test;

import io.joshuasalcedo.accounting.application.AccountingService;
import io.joshuasalcedo.accounting.application.ReportingService;
import io.joshuasalcedo.accounting.application.dto.BalanceCheck;
import io.joshuasalcedo.accounting.domain.core.account.Account;
import io.joshuasalcedo.accounting.domain.core.account.AccountId;
import io.joshuasalcedo.accounting.domain.core.account.ChartOfAccounts;
import io.joshuasalcedo.accounting.domain.core.account.DetailType;
import io.joshuasalcedo.accounting.domain.core.journal.JournalEntry;
import io.joshuasalcedo.accounting.domain.core.money.ExchangeRate;
import io.joshuasalcedo.accounting.domain.core.money.ExchangeRates;
import io.joshuasalcedo.accounting.domain.core.report.GeneralLedger;
import io.joshuasalcedo.accounting.infrastructure.AccountingStorage;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.LocalDate;
import java.util.Optional;
import java.util.Properties;

import static io.joshuasalcedo.accounting.domain.core.money.FiatCurrency.PHP;
import static io.joshuasalcedo.accounting.domain.core.money.FiatCurrency.USD;
import static org.assertj.core.api.Assertions.assertThat;

/** The balance store: kept with every posting, always agreeing with the entries, and rebuildable. */
class BalanceStoreTest {

    private static final LocalDate JAN_10 = LocalDate.of(2026, 1, 10);
    private static final LocalDate JAN_20 = LocalDate.of(2026, 1, 20);
    private static final LocalDate FEB_5 = LocalDate.of(2026, 2, 5);
    private static final LocalDate DEC_31 = LocalDate.of(2026, 12, 31);
    private static final AccountId CASH = new AccountId("10200");
    private static final AccountId USD_SAVINGS = new AccountId("10300");
    private static final AccountId OWNERS_EQUITY = new AccountId("30000");
    private static final AccountId RETAINED_EARNINGS = new AccountId("30300");
    private static final AccountId SALES = new AccountId("40000");
    private static final AccountId RENT = new AccountId("60800");
    private static final ExchangeRates NO_RATES = (from, to, date) -> Optional.empty();

    private Properties database;
    private AccountingService accounting;
    private ReportingService reporting;
    private ChartOfAccounts chart;

    @BeforeEach
    void setUp() {
        database = Databases.h2();
        var ports = AccountingStorage.connect(database, event -> { }, NO_RATES);
        accounting = new AccountingService(ports);
        reporting = new ReportingService(ports);
        chart = accounting.createChartOfAccounts(PHP, true);
        accounting.enableCurrency(chart.id(), USD);
        accounting.addAccount(chart.id(), Account.create(USD_SAVINGS, DetailType.CashAndCashEquivalents.SAVINGS, "USD Savings", USD));
        post(JAN_10, "Owner invests", CASH, OWNERS_EQUITY, "100000.00");
        post(JAN_10, "Sale", CASH, SALES, "2500.00");
        post(JAN_20, "Rent", RENT, CASH, "800.00");
        post(FEB_5, "Sale", CASH, SALES, "1200.50");
        ChartOfAccounts current = reporting.chartOfAccounts(chart.id());
        accounting.postEntry(chart.id(), JournalEntry.create(current, FEB_5, "Owner deposits dollars")
                .debit(current.find(USD_SAVINGS).orElseThrow(), new BigDecimal("100.00"), ExchangeRate.of(USD, PHP, "56.2035", FEB_5))
                .credit(current.find(OWNERS_EQUITY).orElseThrow(), new BigDecimal("5620.35")));
    }

    @Test
    void reportsComeFromTheStoreAndAgreeWithTheEntries() {
        JournalEntry rent = reporting.generalLedger(chart.id(), JAN_20, JAN_20).accounts().stream()
                .flatMap(a -> a.postings().stream()).map(p -> reporting.journalEntry(p.entryId()).orElseThrow())
                .findFirst().orElseThrow();
        accounting.voidEntry(chart.id(), rent.id(), FEB_5, "Wrong month");
        accounting.closeYear(chart.id(), DEC_31, RETAINED_EARNINGS);

        BalanceCheck check = reporting.verifyBalances(chart.id());

        assertThat(check.isCorrect()).as(String.join("\n", check.differences())).isTrue();
        assertThat(reporting.balance(chart.id(), CASH, DEC_31)).isEqualByComparingTo("103700.50");
        assertThat(reporting.foreignBalance(chart.id(), USD_SAVINGS, DEC_31)).isEqualByComparingTo("100");
        assertThat(reporting.balance(chart.id(), SALES, DEC_31)).isEqualByComparingTo("0"); // closed into retained earnings
        assertThat(reporting.incomeStatement(chart.id(), JAN_10, DEC_31).netIncome()).isEqualByComparingTo("3700.50");
        assertThat(reporting.balance(chart.id(), RETAINED_EARNINGS, DEC_31)).isEqualByComparingTo("3700.50");
        assertThat(reporting.trialBalance(chart.id(), DEC_31).isBalanced()).isTrue();
        assertThat(reporting.balanceSheet(chart.id(), DEC_31).isBalanced()).isTrue();
    }

    @Test
    void aGeneralLedgerReadsOnlyItsPeriodButOpensWithTheRightBalance() {
        GeneralLedger february = reporting.generalLedger(chart.id(), FEB_5, FEB_5);

        GeneralLedger.AccountActivity cash = february.accounts().stream()
                .filter(a -> a.account().id().equals(CASH)).findFirst().orElseThrow();
        assertThat(cash.openingBalance()).isEqualByComparingTo("101700.00");
        assertThat(cash.postings()).hasSize(1);
    }

    @Test
    void aDamagedStoreIsCaughtAndRebuilt() throws SQLException {
        sql("UPDATE account_daily_total SET debit = debit + 1 WHERE account_id = '10200' AND total_date = '2026-01-10'");
        sql("DELETE FROM account_daily_total WHERE account_id = '40000' AND total_date = '2026-02-05'");

        BalanceCheck damaged = reporting.verifyBalances(chart.id());
        accounting.rebuildBalances(chart.id());
        BalanceCheck rebuilt = reporting.verifyBalances(chart.id());

        assertThat(damaged.differences()).hasSize(2);
        assertThat(rebuilt.isCorrect()).isTrue();
        assertThat(reporting.balance(chart.id(), CASH, DEC_31)).isEqualByComparingTo("102900.50");
    }

    // ---- helpers

    private void post(LocalDate date, String description, AccountId debit, AccountId credit, String amount) {
        ChartOfAccounts current = reporting.chartOfAccounts(chart.id());
        accounting.postEntry(chart.id(), JournalEntry.create(current, date, description)
                .debit(current.find(debit).orElseThrow(), new BigDecimal(amount))
                .credit(current.find(credit).orElseThrow(), new BigDecimal(amount)));
    }

    /** What someone with direct database access could do. */
    private void sql(String statement) throws SQLException {
        try (Connection c = DriverManager.getConnection(database.getProperty(AccountingStorage.URL),
                database.getProperty(AccountingStorage.USERNAME), database.getProperty(AccountingStorage.PASSWORD));
             Statement s = c.createStatement()) {
            s.execute(statement);
        }
    }
}
