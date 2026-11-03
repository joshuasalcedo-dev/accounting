package io.joshuasalcedo.accounting.domain.core.report;

import io.joshuasalcedo.accounting.domain.core.money.FiatCurrency;
import io.joshuasalcedo.accounting.domain.core.account.DefaultChartOfAccounts;
import io.joshuasalcedo.accounting.domain.Side;
import io.joshuasalcedo.accounting.domain.core.account.Account;
import io.joshuasalcedo.accounting.domain.core.account.AccountId;
import io.joshuasalcedo.accounting.domain.core.account.ChartOfAccounts;
import io.joshuasalcedo.accounting.domain.core.journal.JournalEntryId;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** One small set of books, run through every standard report. */
class ReportTest {

    private static final FiatCurrency PHP = FiatCurrency.PHP;
    private static final LocalDate FROM = LocalDate.of(2026, 1, 1);
    private static final LocalDate TO = LocalDate.of(2026, 12, 31);

    private final ChartOfAccounts chart = DefaultChartOfAccounts.create(PHP);

    private final IncomeStatement incomeStatement = new IncomeStatement(FROM, TO, PHP, List.of(
            balance("40000", "500000"),   // Sales
            balance("40200", "20000"),    // Discounts given (contra)
            balance("50000", "200000"),   // Cost of sales
            balance("60800", "120000"),   // Rent
            balance("61000", "30000"),    // Software subscriptions
            balance("80000", "5000"),     // Interest income
            balance("90000", "15000")));  // Depreciation

    @Test
    void incomeStatementWorksOutProfit() {
        assertThat(incomeStatement.income().total()).isEqualByComparingTo("480000");
        assertThat(incomeStatement.grossProfit()).isEqualByComparingTo("280000");
        assertThat(incomeStatement.operatingIncome()).isEqualByComparingTo("130000");
        assertThat(incomeStatement.netIncome()).isEqualByComparingTo("120000");
        assertThat(incomeStatement.isLoss()).isFalse();
        assertThat(incomeStatement.amountOf("Net income")).hasValueSatisfying(v -> assertThat(v).isEqualByComparingTo("120000"));
    }

    @Test
    void balanceSheetBalancesWithCurrentEarnings() {
        BalanceSheet balanceSheet = new BalanceSheet(TO, PHP, List.of(
                balance("10200", "250000"),   // Cash in bank
                balance("15100", "100000"),   // Machinery
                balance("15900", "15000"),    // Accumulated depreciation (contra)
                balance("20000", "40000"),    // Accounts payable
                balance("30000", "175000")),  // Owner's equity
                incomeStatement.netIncome());

        assertThat(balanceSheet.totalAssets()).isEqualByComparingTo("335000");
        assertThat(balanceSheet.totalLiabilities()).isEqualByComparingTo("40000");
        assertThat(balanceSheet.totalEquity()).isEqualByComparingTo("295000");
        assertThat(balanceSheet.isBalanced()).isTrue();
        assertThat(balanceSheet.isAsOfDate()).isTrue();
        assertThat(balanceSheet.periodText()).isEqualTo("As of 2026-12-31");
    }

    @Test
    void balanceSheetReportsADifferenceWhenItDoesNotBalance() {
        BalanceSheet balanceSheet = new BalanceSheet(TO, PHP,
                List.of(balance("10200", "1000"), balance("30000", "900")), BigDecimal.ZERO);

        assertThat(balanceSheet.isBalanced()).isFalse();
        assertThat(balanceSheet.difference()).isEqualByComparingTo("100");
    }

    @Test
    void trialBalanceSplitsDebitsAndCredits() {
        TrialBalance trialBalance = new TrialBalance(TO, PHP, List.of(
                balance("10200", "250000"),
                balance("15900", "15000"),
                balance("20000", "40000"),
                balance("30000", "195000")));

        assertThat(trialBalance.totalDebits()).isEqualByComparingTo("250000");
        assertThat(trialBalance.totalCredits()).isEqualByComparingTo("250000");
        assertThat(trialBalance.isBalanced()).isTrue();
    }

    @Test
    void changesInEquityAndCashFlowAddUp() {
        ChangesInEquity equity = new ChangesInEquity(FROM, TO, PHP,
                new BigDecimal("150000"), incomeStatement.netIncome(), new BigDecimal("50000"), new BigDecimal("25000"));
        assertThat(equity.closingEquity()).isEqualByComparingTo("295000");

        CashFlowStatement cashFlow = new CashFlowStatement(FROM, TO, PHP, new BigDecimal("100000"), List.of(
                new CashFlowStatement.Item(CashFlowStatement.Activity.OPERATING, "From customers", new BigDecimal("480000")),
                new CashFlowStatement.Item(CashFlowStatement.Activity.OPERATING, "Paid expenses", new BigDecimal("-355000")),
                new CashFlowStatement.Item(CashFlowStatement.Activity.INVESTING, "Equipment", new BigDecimal("-100000")),
                new CashFlowStatement.Item(CashFlowStatement.Activity.FINANCING, "Owner contribution", new BigDecimal("50000"))));
        assertThat(cashFlow.net(CashFlowStatement.Activity.OPERATING)).isEqualByComparingTo("125000");
        assertThat(cashFlow.closingCash()).isEqualByComparingTo("175000");
    }

    @Test
    void generalLedgerKeepsARunningBalance() {
        Account payable = account("20000");
        GeneralLedger ledger = new GeneralLedger(FROM, TO, PHP, List.of(new GeneralLedger.AccountActivity(payable,
                new BigDecimal("10000"), List.of(
                        new GeneralLedger.Posting(LocalDate.of(2026, 3, 1), JournalEntryId.newId(), "Bill", Side.CREDIT, new BigDecimal("50000")),
                        new GeneralLedger.Posting(LocalDate.of(2026, 4, 1), JournalEntryId.newId(), "Paid", Side.DEBIT, new BigDecimal("20000"))))));

        assertThat(ledger.accounts().getFirst().closingBalance()).isEqualByComparingTo("40000");
    }

    @Test
    void reportsRejectBadInput() {
        assertThatThrownBy(() -> new BalanceSheet(TO, PHP, List.of(balance("40000", "1")), BigDecimal.ZERO))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new IncomeStatement(TO, FROM, PHP, List.of()))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private Account account(String code) {
        return chart.find(new AccountId(code)).orElseThrow();
    }

    private AccountBalance balance(String code, String amount) {
        return new AccountBalance(account(code), new BigDecimal(amount));
    }
}
