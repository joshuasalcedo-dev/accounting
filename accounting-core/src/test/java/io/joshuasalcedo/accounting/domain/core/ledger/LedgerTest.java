package io.joshuasalcedo.accounting.domain.core.ledger;

import io.joshuasalcedo.accounting.domain.core.money.FiatCurrency;
import io.joshuasalcedo.accounting.domain.core.account.DefaultChartOfAccounts;
import io.joshuasalcedo.accounting.domain.Side;
import io.joshuasalcedo.accounting.domain.core.TransactionId;
import io.joshuasalcedo.accounting.domain.core.account.Account;
import io.joshuasalcedo.accounting.domain.core.account.AccountId;
import io.joshuasalcedo.accounting.domain.core.account.ChartOfAccounts;
import io.joshuasalcedo.accounting.domain.core.account.DetailType;
import io.joshuasalcedo.accounting.domain.core.journal.JournalEntry;
import io.joshuasalcedo.accounting.domain.core.report.AccountBalance;
import io.joshuasalcedo.accounting.domain.core.report.BalanceSheet;
import io.joshuasalcedo.accounting.domain.core.report.GeneralLedger;
import io.joshuasalcedo.accounting.domain.core.report.IncomeStatement;
import io.joshuasalcedo.accounting.domain.core.report.TrialBalance;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** One month of a small business, run through the ledger. */
class LedgerTest {

    private static final FiatCurrency PHP = FiatCurrency.PHP;
    private static final LocalDate JAN_1 = LocalDate.of(2026, 1, 1);
    private static final LocalDate JAN_31 = LocalDate.of(2026, 1, 31);

    private static final String CASH_ON_HAND = "10100";
    private static final String BANK = "10200";
    private static final String RECEIVABLE = "11000";
    private static final String EQUIPMENT = "15100";
    private static final String ACCUMULATED_DEPRECIATION = "15900";
    private static final String PAYABLE = "20000";
    private static final String OWNERS_EQUITY = "30000";
    private static final String SALES = "40000";
    private static final String RENT = "60800";
    private static final String DEPRECIATION = "90000";

    private final ChartOfAccounts chart = DefaultChartOfAccounts.create(PHP);
    private final TransactionId sale = TransactionId.newId();
    private final List<JournalEntry> entries = new ArrayList<>();
    private Ledger ledger;

    @BeforeEach
    void bookJanuary() {
        post(JAN_1, "Owner puts in capital", null, BANK, OWNERS_EQUITY, "100000");
        post(day(5), "Buy equipment", null, EQUIPMENT, BANK, "60000");
        post(day(10), "Sale on account", sale, RECEIVABLE, SALES, "50000");
        post(day(15), "Customer pays part of the sale", sale, BANK, RECEIVABLE, "30000");
        post(day(20), "Rent bill", null, RENT, PAYABLE, "12000");
        post(day(25), "Pay rent bill", null, PAYABLE, BANK, "12000");
        post(JAN_31, "Depreciation for January", null, DEPRECIATION, ACCUMULATED_DEPRECIATION, "1000");
        post(LocalDate.of(2026, 2, 2), "Cash sale in February", null, CASH_ON_HAND, SALES, "5000");
        ledger = new Ledger(chart, entries);
    }

    @Test
    void balancesFollowEachAccountsNormalSide() {
        assertThat(ledger.balance(id(BANK), JAN_31)).isEqualByComparingTo("58000");
        assertThat(ledger.balance(id(RECEIVABLE), JAN_31)).isEqualByComparingTo("20000");
        assertThat(ledger.balance(id(PAYABLE), JAN_31)).isEqualByComparingTo("0");
        assertThat(ledger.balance(id(ACCUMULATED_DEPRECIATION), JAN_31)).isEqualByComparingTo("1000");
        assertThat(ledger.balance(id(SALES), JAN_31)).isEqualByComparingTo("50000");
        assertThat(ledger.balance(id(SALES), LocalDate.of(2026, 2, 28))).isEqualByComparingTo("55000");
    }

    @Test
    void balancesLeaveOutLaterPostingsAndZeroAccounts() {
        List<AccountBalance> balances = ledger.balances(JAN_31);

        assertThat(balances).extracting(b -> b.account().id().value())
                .contains(BANK, RECEIVABLE, EQUIPMENT, SALES)
                .doesNotContain(PAYABLE, CASH_ON_HAND);
    }

    @Test
    void findsAnAccountsPostingsAndATransactionsPostings() {
        assertThat(ledger.postings(id(BANK))).hasSize(4);
        assertThat(ledger.postings(id(BANK), day(10), day(20))).singleElement()
                .satisfies(p -> {
                    assertThat(p.side()).isEqualTo(Side.DEBIT);
                    assertThat(p.amount()).isEqualByComparingTo("30000");
                    assertThat(p.transaction()).contains(sale);
                });
        assertThat(ledger.postings(sale)).hasSize(4)
                .extracting(p -> p.accountId().value()).containsOnly(RECEIVABLE, SALES, BANK);
        assertThat(ledger.change(id(BANK), day(10), JAN_31)).isEqualByComparingTo("18000");
    }

    @Test
    void findsPostingsByReferenceId() {
        JournalEntry invoice = JournalEntry.create(chart, JAN_31, "Invoice to client")
                .withReference("INV-0001")
                .debit(account(RECEIVABLE), new BigDecimal("7000"))
                .credit(account(SALES), new BigDecimal("7000"));
        invoice.post(chart);
        entries.add(invoice);
        Ledger withInvoice = new Ledger(chart, entries);

        assertThat(withInvoice.postings("INV-0001")).hasSize(2)
                .allSatisfy(p -> assertThat(p.reference()).contains("INV-0001"));
        assertThat(withInvoice.postings("INV-9999")).isEmpty();
    }

    @Test
    void trialBalanceIsInBalance() {
        TrialBalance trialBalance = ledger.trialBalance(JAN_31);

        assertThat(trialBalance.totalDebits()).isEqualByComparingTo("151000");
        assertThat(trialBalance.totalCredits()).isEqualByComparingTo("151000");
        assertThat(trialBalance.isBalanced()).isTrue();
    }

    @Test
    void incomeStatementCoversOnlyThePeriod() {
        IncomeStatement january = ledger.incomeStatement(JAN_1, JAN_31);
        IncomeStatement february = ledger.incomeStatement(LocalDate.of(2026, 2, 1), LocalDate.of(2026, 2, 28));

        assertThat(january.netIncome()).isEqualByComparingTo("37000");
        assertThat(february.netIncome()).isEqualByComparingTo("5000");
    }

    @Test
    void balanceSheetBalancesWithUnclosedEarnings() {
        BalanceSheet balanceSheet = ledger.balanceSheet(JAN_31);

        assertThat(balanceSheet.totalAssets()).isEqualByComparingTo("137000");
        assertThat(balanceSheet.currentEarnings()).isEqualByComparingTo("37000");
        assertThat(balanceSheet.totalLiabilitiesAndEquity()).isEqualByComparingTo("137000");
        assertThat(balanceSheet.isBalanced()).isTrue();
    }

    @Test
    void generalLedgerRunsFromOpeningToClosingBalance() {
        GeneralLedger february = ledger.generalLedger(LocalDate.of(2026, 2, 1), LocalDate.of(2026, 2, 28));

        GeneralLedger.AccountActivity bank = february.accounts().stream()
                .filter(a -> a.account().id().value().equals(BANK)).findFirst().orElseThrow();
        assertThat(bank.openingBalance()).isEqualByComparingTo("58000");
        assertThat(bank.postings()).isEmpty();
        assertThat(bank.closingBalance()).isEqualByComparingTo("58000");

        GeneralLedger.AccountActivity cash = february.accounts().stream()
                .filter(a -> a.account().id().value().equals(CASH_ON_HAND)).findFirst().orElseThrow();
        assertThat(cash.openingBalance()).isEqualByComparingTo("0");
        assertThat(cash.closingBalance()).isEqualByComparingTo("5000");
    }

    @Test
    void parentBalanceIncludesItsChildren() {
        AccountId bdo = new AccountId("10210");
        chart.addUnder(id(BANK), Account.create(bdo, DetailType.CashAndCashEquivalents.SAVINGS, "BDO Savings", PHP));
        post(JAN_31, "Move money to BDO", null, "10210", BANK, "8000");
        Ledger withChild = new Ledger(chart, entries);

        assertThat(withChild.balance(id(BANK), JAN_31)).isEqualByComparingTo("50000");
        assertThat(withChild.balance(bdo, JAN_31)).isEqualByComparingTo("8000");
        assertThat(withChild.balanceWithChildren(id(BANK), JAN_31)).isEqualByComparingTo("58000");
    }

    @Test
    void refusesDraftsAndAccountsOutsideTheChart() {
        JournalEntry draft = JournalEntry.create(chart, JAN_31, "Not posted")
                .debit(account(BANK), BigDecimal.ONE).credit(account(SALES), BigDecimal.ONE);
        assertThatThrownBy(() -> new Ledger(chart, List.of(draft)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("not posted");

        Account outsider = Account.create(new AccountId("10999"), DetailType.CashAndCashEquivalents.SAVINGS, PHP);
        ChartOfAccounts otherBooks = ChartOfAccounts.create(PHP);
        otherBooks.add(outsider);
        otherBooks.add(account(SALES));
        JournalEntry stray = JournalEntry.create(otherBooks, JAN_31, "Another business's sale")
                .debit(outsider, BigDecimal.ONE).credit(account(SALES), BigDecimal.ONE);
        stray.post(otherBooks);
        assertThatThrownBy(() -> new Ledger(chart, List.of(stray)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("another set of books");
    }

    private void post(LocalDate date, String description, TransactionId transaction,
                      String debit, String credit, String amount) {
        JournalEntry entry = transaction == null
                ? JournalEntry.create(chart, date, description)
                : JournalEntry.create(chart, date, description, transaction);
        entry.debit(account(debit), new BigDecimal(amount)).credit(account(credit), new BigDecimal(amount)).post(chart);
        entries.add(entry);
    }

    private Account account(String code) {
        return chart.find(id(code)).orElseThrow();
    }

    private static AccountId id(String code) {
        return new AccountId(code);
    }

    private static LocalDate day(int dayOfJanuary) {
        return LocalDate.of(2026, 1, dayOfJanuary);
    }
}
