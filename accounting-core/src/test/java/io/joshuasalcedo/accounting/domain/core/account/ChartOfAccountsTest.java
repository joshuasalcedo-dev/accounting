package io.joshuasalcedo.accounting.domain.core.account;

import io.joshuasalcedo.accounting.domain.core.money.FiatCurrency;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;


import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ChartOfAccountsTest {

    private static final FiatCurrency PHP = FiatCurrency.PHP;
    private static final FiatCurrency USD = FiatCurrency.USD;
    private static final AccountId BANK = new AccountId("10200");
    private static final AccountId BDO = new AccountId("10210");

    private ChartOfAccounts chart;

    @BeforeEach
    void setUp() {
        chart = ChartOfAccounts.create(PHP);
        chart.add(Account.create(BANK, DetailType.CashAndCashEquivalents.CASH_AND_CASH_EQUIVALENTS, "Cash in bank", PHP));
        chart.pullEvents();
    }

    @Test
    void addsAnAccountAndRecordsAnEvent() {
        chart.add(Account.create(new AccountId("40000"), DetailType.Income.SALES_RETAIL, PHP));

        assertThat(chart.find(new AccountId("40000"))).isPresent();
        assertThat(chart.pullEvents()).singleElement().isInstanceOf(ChartOfAccountsEvent.AccountAdded.class);
    }

    @Test
    void rejectsADuplicateId() {
        assertThatThrownBy(() -> chart.add(Account.create(BANK, DetailType.CashAndCashEquivalents.SAVINGS, PHP)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("already in the chart");
    }

    @Test
    void addsAChildUnderAParentOfTheSameTypeAndCurrency() {
        chart.addUnder(BANK, Account.create(BDO, DetailType.CashAndCashEquivalents.SAVINGS, "BDO Savings", PHP));

        assertThat(chart.children(BANK)).extracting(Account::id).containsExactly(BDO);
        assertThat(chart.find(BDO).orElseThrow().parentId()).contains(BANK);
        assertThat(chart.topLevel()).extracting(Account::id).containsExactly(BANK);
    }

    @Test
    void rejectsAChildOfAnotherTypeOrCurrency() {
        assertThatThrownBy(() -> chart.addUnder(BANK, Account.create(new AccountId("12000"), DetailType.CurrentAssets.INVENTORY, PHP)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> chart.addUnder(BANK, Account.create(BDO, DetailType.CashAndCashEquivalents.SAVINGS, USD)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void renamesAndDeactivatesThroughTheChart() {
        chart.rename(BANK, "Bank accounts");
        chart.deactivate(BANK);
        chart.deactivate(BANK); // already inactive: no second event

        assertThat(chart.find(BANK).orElseThrow().name()).isEqualTo("Bank accounts");
        assertThat(chart.find(BANK).orElseThrow().isActive()).isFalse();
        assertThat(chart.pullEvents()).hasSize(2);
    }

    @Test
    void protectsAParentThatStillHasChildren() {
        chart.addUnder(BANK, Account.create(BDO, DetailType.CashAndCashEquivalents.SAVINGS, PHP));

        assertThatThrownBy(() -> chart.deactivate(BANK)).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> chart.remove(BANK, (c, id) -> true)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void removesOnlyWhenTheValidatorAllows() {
        assertThatThrownBy(() -> chart.remove(BANK, (c, id) -> false))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("cannot be deleted");
        assertThat(chart.find(BANK)).isPresent();

        chart.remove(BANK, (c, id) -> true);
        assertThat(chart.find(BANK)).isEmpty();
    }

    @Test
    void groupsAccountsByCurrency() {
        chart.enableCurrency(USD);
        chart.add(Account.create(new AccountId("10220"), DetailType.CashAndCashEquivalents.SAVINGS, "USD Savings", USD));

        assertThat(chart.accountsByCurrency()).containsOnlyKeys(PHP, USD);
        assertThat(chart.accounts(USD)).extracting(Account::name).containsExactly("USD Savings");
    }
}
