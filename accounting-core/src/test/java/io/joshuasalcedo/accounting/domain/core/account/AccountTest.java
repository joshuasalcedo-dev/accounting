package io.joshuasalcedo.accounting.domain.core.account;

import io.joshuasalcedo.accounting.domain.core.money.FiatCurrency;
import io.joshuasalcedo.accounting.domain.Side;
import org.junit.jupiter.api.Test;


import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AccountTest {

    private static final FiatCurrency PHP = FiatCurrency.PHP;

    @Test
    void createsAnAccountWithItsTypeAndCategoryFromTheDetail() {
        Account account = Account.create(new AccountId("10210"), DetailType.CashAndCashEquivalents.SAVINGS,
                "BDO Savings", PHP);

        assertThat(account.name()).isEqualTo("BDO Savings");
        assertThat(account.type()).isEqualTo(AccountType.CASH_AND_CASH_EQUIVALENTS);
        assertThat(account.category()).isEqualTo(AccountCategory.ASSET);
        assertThat(account.isActive()).isTrue();
        assertThat(account.parentId()).isEmpty();
    }

    @Test
    void isNamedAfterItsDetailWhenNoNameIsGiven() {
        Account account = Account.create(new AccountId("60800"), DetailType.Expenses.RENT_OR_LEASE_OF_BUILDINGS, PHP);

        assertThat(account.name()).isEqualTo("Rent or lease of buildings");
    }

    @Test
    void rejectsAnIdOutsideItsAccountTypesRange() {
        assertThatThrownBy(() -> Account.create(new AccountId("10300"), DetailType.FixedAssets.VEHICLES, PHP))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("15000-17999");
    }

    @Test
    void rejectsABlankName() {
        assertThatThrownBy(() -> Account.create(new AccountId("10100"), DetailType.CashAndCashEquivalents.CASH_ON_HAND, " ", PHP))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void changesReturnNewCopiesAndLeaveTheOriginalAlone() {
        Account original = Account.create(new AccountId("10100"), DetailType.CashAndCashEquivalents.CASH_ON_HAND, "Cash", PHP);

        Account renamed = original.renamed("Petty cash");
        Account inactive = original.deactivated();

        assertThat(original.name()).isEqualTo("Cash");
        assertThat(original.isActive()).isTrue();
        assertThat(renamed.name()).isEqualTo("Petty cash");
        assertThat(inactive.isActive()).isFalse();
        assertThat(inactive.reactivated().isActive()).isTrue();
    }

    @Test
    void normalSideFollowsTheCategoryAndFlipsForContraDetails() {
        assertThat(account("10100", DetailType.CashAndCashEquivalents.CASH_ON_HAND).normalSide()).isEqualTo(Side.DEBIT);
        assertThat(account("20000", DetailType.AccountsPayable.ACCOUNTS_PAYABLE_A_P).normalSide()).isEqualTo(Side.CREDIT);
        assertThat(account("40000", DetailType.Income.SALES_RETAIL).normalSide()).isEqualTo(Side.CREDIT);
        assertThat(account("60000", DetailType.Expenses.UTILITIES).normalSide()).isEqualTo(Side.DEBIT);

        assertThat(account("15900", DetailType.FixedAssets.ACCUMULATED_DEPRECIATION_ON_PROPERTY_PLANT_AND_EQUIPMENT)
                .normalSide()).isEqualTo(Side.CREDIT);
        assertThat(account("30100", DetailType.OwnersEquity.PARTNER_DISTRIBUTIONS).normalSide()).isEqualTo(Side.DEBIT);
        assertThat(account("40200", DetailType.Income.DISCOUNTS_REFUNDS_GIVEN).normalSide()).isEqualTo(Side.DEBIT);
    }

    private static Account account(String code, DetailType detail) {
        return Account.create(new AccountId(code), detail, PHP);
    }
}
