package io.joshuasalcedo.accounting.application;

import io.joshuasalcedo.accounting.domain.core.money.FiatCurrency;
import io.joshuasalcedo.accounting.domain.core.account.Account;
import io.joshuasalcedo.accounting.domain.core.account.AccountCategory;
import io.joshuasalcedo.accounting.domain.core.account.ChartOfAccounts;
import org.junit.jupiter.api.Test;


import static org.assertj.core.api.Assertions.assertThat;

class DefaultChartOfAccountsTest {

    private static final FiatCurrency PHP = FiatCurrency.PHP;

    @Test
    void createsAChartCoveringEveryCategory() {
        ChartOfAccounts chart = DefaultChartOfAccounts.create(PHP);

        assertThat(chart.accounts()).hasSize(DefaultChartOfAccounts.accounts(PHP).size());
        for (AccountCategory category : AccountCategory.values()) {
            assertThat(chart.accounts(category)).as(category.displayName()).isNotEmpty();
        }
    }

    @Test
    void everyAccountIsActiveInTheGivenCurrencyAndInItsTypesRange() {
        assertThat(DefaultChartOfAccounts.accounts(PHP)).allSatisfy(account -> {
            assertThat(account.currency()).isEqualTo(PHP);
            assertThat(account.isActive()).isTrue();
            assertThat(account.type().accepts(account.id())).isTrue();
        });
    }

    @Test
    void accountIdsAreUnique() {
        assertThat(DefaultChartOfAccounts.accounts(PHP)).extracting(Account::id).doesNotHaveDuplicates();
    }
}
