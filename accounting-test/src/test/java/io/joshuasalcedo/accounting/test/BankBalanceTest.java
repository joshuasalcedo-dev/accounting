package io.joshuasalcedo.accounting.test;

import io.joshuasalcedo.accounting.application.AccountingPorts;
import io.joshuasalcedo.accounting.application.AccountingService;
import io.joshuasalcedo.accounting.application.ReportingService;
import io.joshuasalcedo.accounting.application.dto.BusinessSetup;
import io.joshuasalcedo.accounting.domain.core.account.Account;
import io.joshuasalcedo.accounting.domain.core.account.AccountId;
import io.joshuasalcedo.accounting.domain.core.account.ChartOfAccounts;
import io.joshuasalcedo.accounting.domain.core.account.ChartOfAccountsId;
import io.joshuasalcedo.accounting.domain.core.account.DetailType;
import io.joshuasalcedo.accounting.domain.core.journal.JournalEntry;
import io.joshuasalcedo.accounting.infrastructure.AccountingStorage;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static io.joshuasalcedo.accounting.domain.core.money.FiatCurrency.PHP;
import static io.joshuasalcedo.accounting.domain.core.money.FiatCurrency.USD;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** A bank account (a bank detail type) never goes below zero; clearing accounts and e-wallets are not held to it. */
class BankBalanceTest {

    private static final ChartOfAccountsId BOOKS = new ChartOfAccountsId(UUID.fromString("00000000-0000-4000-8000-0000000000bb"));
    private static final LocalDate JAN_10 = LocalDate.of(2026, 1, 10);
    private static final LocalDate JAN_20 = LocalDate.of(2026, 1, 20);
    private static final AccountId BANK = new AccountId("10250");
    private static final AccountId CLEARING = new AccountId("10260");
    private static final AccountId OWNERS_EQUITY = new AccountId("30000");
    private static final AccountId BANK_CHARGES = new AccountId("60100");

    private AccountingService accounting;
    private ReportingService reporting;

    @BeforeEach
    void setUp() {
        AccountingPorts ports = AccountingStorage.builder()
                .url("jdbc:h2:mem:bank-" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1", "sa", "").connect();
        accounting = new AccountingService(ports);
        reporting = new ReportingService(ports);
        accounting.setUpBooks(new BusinessSetup(BOOKS, PHP, "general", Set.of(USD)));
        accounting.addAccount(BOOKS, Account.create(BANK, DetailType.CashAndCashEquivalents.SAVINGS, "UnionBank", PHP));
        accounting.addAccount(BOOKS, Account.create(CLEARING, DetailType.CashAndCashEquivalents.CASH_AND_CASH_EQUIVALENTS,
                "Cash received", PHP));
    }

    @AfterEach
    void tearDown() {
        accounting.close();
    }

    @Test
    void aBankAccountCannotGoBelowZero() {
        post(JAN_10, "Owner puts money in", BANK, OWNERS_EQUITY, "100.00");
        post(JAN_10, "Fee", BANK_CHARGES, BANK, "100.00");   // down to zero is fine

        assertThatThrownBy(() -> post(JAN_10, "Another fee", BANK_CHARGES, BANK, "0.01"))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("can't go below zero");
        assertThat(reporting.balance(BOOKS, BANK, JAN_20)).isEqualByComparingTo("0");
    }

    @Test
    void aBackDatedPaymentMayNotOverdrawALaterDay() {
        post(JAN_10, "Owner puts money in", BANK, OWNERS_EQUITY, "100.00");
        post(JAN_20, "Rent", BANK_CHARGES, BANK, "100.00");

        assertThatThrownBy(() -> post(JAN_10, "Fee, entered late", BANK_CHARGES, BANK, "50.00"))
                .hasMessageContaining("on " + JAN_20);
    }

    @Test
    void importedHistoryStartsFromItsOpeningBalance() {
        accounting.recordOpeningBalances(BOOKS, JAN_10.minusDays(1), Map.of(BANK, new BigDecimal("500.00")));
        post(JAN_10, "Fee", BANK_CHARGES, BANK, "500.00");

        assertThat(reporting.balance(BOOKS, BANK, JAN_20)).isEqualByComparingTo("0");
    }

    @Test
    void anOpeningBalanceInTheOtherCurrencyBalancesWhenOpeningEquityIsInItToo() {
        AccountingPorts ports = AccountingStorage.builder()
                .url("jdbc:h2:mem:bank-usd-" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1", "sa", "")
                .rates((from, to, date) -> java.util.Optional.of(io.joshuasalcedo.accounting.domain.core.money.ExchangeRate.of(
                        from, to, from == PHP ? "0.015758" : "63.461", date)))
                .connect();
        var usdBooks = new AccountingService(ports);
        var usdReports = new ReportingService(ports);
        var id = new ChartOfAccountsId(UUID.randomUUID());
        usdBooks.setUpBooks(new BusinessSetup(id, USD, "general", Set.of(PHP)));
        usdBooks.addAccount(id, Account.create(BANK, DetailType.CashAndCashEquivalents.SAVINGS, "UnionBank", PHP));
        var opening = usdReports.chartOfAccounts(id).accounts().stream()
                .filter(a -> a.detailType() == DetailType.OwnersEquity.OPENING_BALANCE_EQUITY).findFirst().orElseThrow();
        usdBooks.removeAccount(id, opening.id());
        usdBooks.addAccount(id, Account.create(opening.id(), DetailType.OwnersEquity.OPENING_BALANCE_EQUITY,
                "Opening balance equity", PHP));

        usdBooks.recordOpeningBalances(id, JAN_10, Map.of(BANK, new BigDecimal("217.39")));

        assertThat(usdReports.foreignBalance(id, BANK, JAN_20)).isEqualByComparingTo("217.39");
        assertThat(usdReports.trialBalance(id, JAN_20).isBalanced()).isTrue();
        usdBooks.close();
    }

    @Test
    void aClearingAccountIsNotABank() {
        post(JAN_10, "Paid before the money is in", BANK_CHARGES, CLEARING, "10.00");

        assertThat(reporting.balance(BOOKS, CLEARING, JAN_20)).isEqualByComparingTo("-10.00");
    }

    private void post(LocalDate date, String description, AccountId debit, AccountId credit, String amount) {
        ChartOfAccounts chart = reporting.chartOfAccounts(BOOKS);
        accounting.postEntry(BOOKS, JournalEntry.create(chart, date, description)
                .debit(chart.find(debit).orElseThrow(), new BigDecimal(amount))
                .credit(chart.find(credit).orElseThrow(), new BigDecimal(amount)));
    }
}
