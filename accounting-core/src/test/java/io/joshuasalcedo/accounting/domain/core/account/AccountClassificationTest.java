package io.joshuasalcedo.accounting.domain.core.account;

import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** AccountId, AccountType, DetailType and AccountDetails. */
class AccountClassificationTest {

    @Test
    void accountIdIsFiveDigitsNotStartingWithZero() {
        assertThat(new AccountId("10100").number()).isEqualTo(10100);
        assertThatThrownBy(() -> new AccountId("09999")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new AccountId("1010")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new AccountId("1010a")).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void everyCodeBelongsToExactlyOneAccountType() {
        IntStream.rangeClosed(10000, 99999).forEach(n -> {
            AccountId id = new AccountId(String.valueOf(n));
            long owners = Arrays.stream(AccountType.values()).filter(t -> t.accepts(id)).count();
            assertThat(owners).as("types owning %s", n).isEqualTo(1);
        });
    }

    @Test
    void everyDetailBelongsToTheTypeThatListsIt() {
        for (AccountType type : AccountType.values()) {
            assertThat(type.details()).as(type.displayName()).isNotEmpty()
                    .allSatisfy(d -> assertThat(d.type()).isEqualTo(type));
        }
    }

    @Test
    void onlyAssetAndLiabilityTypesHaveATerm() {
        for (AccountType type : AccountType.values()) {
            boolean termed = type.category() == AccountCategory.ASSET || type.category() == AccountCategory.LIABILITY;
            assertThat(type.term().isPresent()).as(type.displayName()).isEqualTo(termed);
        }
    }

    @Test
    void accountDetailsRequireTheDetailToBelongToTheType() {
        var details = new AccountDetails(AccountType.CASH_AND_CASH_EQUIVALENTS, DetailType.CashAndCashEquivalents.SAVINGS);
        assertThat(details.displayName()).isEqualTo("Cash and cash equivalents / Savings");
        assertThat(details).isEqualTo(AccountDetails.of(DetailType.CashAndCashEquivalents.SAVINGS));

        assertThatThrownBy(() -> new AccountDetails(AccountType.EXPENSES, DetailType.CashAndCashEquivalents.SAVINGS))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Savings");
        assertThat(AccountDetails.isValid(AccountType.EXPENSES, DetailType.CashAndCashEquivalents.SAVINGS)).isFalse();
        assertThat(AccountDetails.isValid(AccountType.EXPENSES, null)).isFalse();
    }
}
