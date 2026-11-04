package io.joshuasalcedo.accounting.domain.core.account;

import io.joshuasalcedo.accounting.domain.core.money.FiatCurrency;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** An account id is its code plus the account's own UUID; ids are equal by code. */
class AccountIdTest {

    @Test
    void idsAreEqualByCodeWhateverTheirUuid() {
        AccountId stored = new AccountId("40100", UUID.randomUUID());

        assertThat(new AccountId("40100")).isEqualTo(stored).hasSameHashCodeAs(stored);
        assertThat(new AccountId("40100", UUID.randomUUID())).isEqualTo(stored);
        assertThat(new AccountId("40110")).isNotEqualTo(stored);
    }

    @Test
    void aNewAccountGetsItsOwnUuidAndKeepsItThroughEveryCopy() {
        Account account = Account.create(new AccountId("40100"), DetailType.Income.COMMISSION_INCOME,
                "Commission", FiatCurrency.USD);
        UUID uuid = account.id().id();

        assertThat(uuid).isNotNull();
        assertThat(account.renamed("Commissions").id().id()).isEqualTo(uuid);
        assertThat(account.deactivated().id().id()).isEqualTo(uuid);
        assertThat(account.deactivated().reactivated().id().id()).isEqualTo(uuid);
    }

    @Test
    void twoNewAccountsGetDifferentUuids() {
        Account one = Account.create(new AccountId("40100"), DetailType.Income.COMMISSION_INCOME, "A", FiatCurrency.USD);
        Account two = Account.create(new AccountId("40100"), DetailType.Income.COMMISSION_INCOME, "A", FiatCurrency.USD);

        assertThat(one.id().id()).isNotEqualTo(two.id().id());
    }

    @Test
    void aStoredAccountComesBackWithItsUuid() {
        UUID uuid = UUID.fromString("7c86e342-e336-5a0c-8051-7e3053c5757d");
        Account restored = Account.restore(new AccountId("40410", uuid),
                AccountDetails.of(DetailType.Income.SERVICE_FEE_INCOME), "Professional services", FiatCurrency.USD,
                true, null);

        assertThat(restored.id().id()).isEqualTo(uuid);
    }

    @Test
    void theChartKeepsAnAccountsUuidWhenItIsRenamed() {
        ChartOfAccounts chart = ChartOfAccounts.create(ChartOfAccountsId.newId(), FiatCurrency.USD);
        Account account = Account.create(new AccountId("40100"), DetailType.Income.COMMISSION_INCOME, "Commission",
                FiatCurrency.USD);
        chart.add(account);
        chart.rename(new AccountId("40100"), "Commissions");

        assertThat(chart.find(new AccountId("40100")).orElseThrow().id().id()).isEqualTo(account.id().id());
    }
}
