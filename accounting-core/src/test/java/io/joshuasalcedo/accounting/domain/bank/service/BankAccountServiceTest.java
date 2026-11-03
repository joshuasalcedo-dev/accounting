package io.joshuasalcedo.accounting.domain.bank.service;

import io.joshuasalcedo.accounting.domain.core.account.DefaultChartOfAccounts;
import io.joshuasalcedo.accounting.domain.bank.BankAccountEvent;
import io.joshuasalcedo.accounting.domain.bank.entity.BankAccount;
import io.joshuasalcedo.accounting.domain.core.account.Account;
import io.joshuasalcedo.accounting.domain.core.account.AccountId;
import io.joshuasalcedo.accounting.domain.core.account.AccountType;
import io.joshuasalcedo.accounting.domain.core.account.ChartOfAccounts;
import io.joshuasalcedo.accounting.domain.core.account.ChartOfAccountsEvent;
import io.joshuasalcedo.accounting.domain.core.account.DetailType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static io.joshuasalcedo.accounting.domain.core.money.FiatCurrency.PHP;
import static io.joshuasalcedo.accounting.domain.core.money.FiatCurrency.USD;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The service only works on what it is given: a chart and a lookup. Nothing is saved here. */
class BankAccountServiceTest {

    private static final AccountId BANK = new AccountId("10200");
    private static final AccountId BDO = new AccountId("10210");
    private static final AccountId USD_SAVINGS = new AccountId("10220");

    private final BankAccountService service = new BankAccountService();
    private final List<BankAccount> saved = new ArrayList<>(); // stands in for the application's repository
    private final LinkedBankAccount linked = (chartId, accountId) ->
            saved.stream().filter(b -> b.isLinkedTo(chartId, accountId)).findFirst();
    private ChartOfAccounts chart;

    @BeforeEach
    void setUp() {
        chart = DefaultChartOfAccounts.create(PHP);
        chart.addUnder(BANK, Account.create(BDO, DetailType.CashAndCashEquivalents.SAVINGS, "BDO Savings", PHP));
        chart.enableCurrency(USD);
        chart.add(Account.create(USD_SAVINGS, DetailType.CashAndCashEquivalents.SAVINGS, "BDO Dollar Savings", USD));
        chart.pullEvents();
    }

    @Test
    void createsABankAccountForABankLedgerAccount() {
        BankAccount bdo = service.create(chart, BDO, linked, "BDO Unibank", "Makati", "Joshua Salcedo", "1234");

        assertThat(bdo.isLinkedTo(chart.id(), BDO)).isTrue();
        assertThat(bdo.pullEvents()).singleElement().isInstanceOf(BankAccountEvent.BankAccountCreated.class);
    }

    @Test
    void currencyAndKindComeFromTheLedgerAccount() {
        BankAccount dollars = service.create(chart, USD_SAVINGS, linked, "BDO Unibank", null, "Joshua Salcedo", "5678");

        Account ledgerAccount = service.ledgerAccount(chart, dollars);
        assertThat(ledgerAccount.currency()).isEqualTo(USD);
        assertThat(ledgerAccount.detailType()).isEqualTo(DetailType.CashAndCashEquivalents.SAVINGS);
    }

    @Test
    void linksCreditCardsAndEWallets() {
        BankAccount card = service.create(chart, new AccountId("21000"), linked, "BPI", null, "Joshua Salcedo", "9876");
        BankAccount gcash = service.openBankAccount(chart, null,
                Account.create(new AccountId("10400"), DetailType.CashAndCashEquivalents.E_WALLET, "GCash", PHP),
                linked, "GCash", null, "Joshua Salcedo", "0917");

        assertThat(service.ledgerAccount(chart, card).detailType()).isEqualTo(DetailType.CreditCard.CREDIT_CARD);
        assertThat(service.ledgerAccount(chart, gcash).type()).isEqualTo(AccountType.CASH_AND_CASH_EQUIVALENTS);
    }

    @Test
    void refusesTheWrongKindOfAccount() {
        assertThatThrownBy(() -> service.create(chart, new AccountId("40000"), linked, "BDO", null, "J", "1234"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Income");
        assertThatThrownBy(() -> service.create(chart, new AccountId("10100"), linked, "BDO", null, "J", "1234"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("cash on hand");
        assertThatThrownBy(() -> service.create(chart, new AccountId("10999"), linked, "BDO", null, "J", "1234"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("not in the chart");

        chart.deactivate(USD_SAVINGS);
        assertThatThrownBy(() -> service.create(chart, USD_SAVINGS, linked, "BDO", null, "J", "1234"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("inactive");
    }

    @Test
    void allowsOnlyOneBankAccountPerLedgerAccount() {
        saved.add(service.create(chart, BDO, linked, "BDO Unibank", null, "Joshua Salcedo", "1234"));

        assertThatThrownBy(() -> service.create(chart, BDO, linked, "BDO Unibank", null, "Joshua Salcedo", "4321"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("already linked");
    }

    @Test
    void opensALedgerAccountAndItsBankAccountInOneStep() {
        AccountId bpi = new AccountId("10230");
        BankAccount opened = service.openBankAccount(chart, BANK,
                Account.create(bpi, DetailType.CashAndCashEquivalents.TRANSACTION, "BPI Checking", PHP),
                LinkedBankAccount.none(), "BPI", "Ortigas", "Joshua Salcedo", "4321");

        assertThat(chart.find(bpi)).hasValueSatisfying(a -> assertThat(a.parentId()).contains(BANK));
        assertThat(opened.isLinkedTo(chart.id(), bpi)).isTrue();
        assertThat(chart.pullEvents()).singleElement().isInstanceOf(ChartOfAccountsEvent.AccountAdded.class);
        assertThat(opened.pullEvents()).singleElement().isInstanceOf(BankAccountEvent.BankAccountCreated.class);
    }

    @Test
    void openingChangesNothingIfAnyCheckFails() {
        AccountId bpi = new AccountId("10230");
        Account checking = Account.create(bpi, DetailType.CashAndCashEquivalents.TRANSACTION, "BPI Checking", PHP);

        assertThatThrownBy(() -> service.openBankAccount(chart, BANK, checking, linked, "BPI", null, "J", "12345678"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.openBankAccount(chart, new AccountId("21000"), checking, linked, "BPI", null, "J", "4321"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.openBankAccount(chart, BANK,
                Account.create(new AccountId("40500"), DetailType.Income.SALES_RETAIL, PHP), linked, "BPI", null, "J", "4321"))
                .isInstanceOf(IllegalArgumentException.class);

        assertThat(chart.find(bpi)).isEmpty();
        assertThat(chart.pullEvents()).isEmpty();
    }

    @Test
    void refusesABankAccountFromAnotherSetOfBooks() {
        BankAccount bdo = service.create(chart, BDO, linked, "BDO", null, "J", "1234");
        ChartOfAccounts otherBooks = DefaultChartOfAccounts.create(PHP);

        assertThatThrownBy(() -> service.ledgerAccount(otherBooks, bdo))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("another set of books");
    }
}
