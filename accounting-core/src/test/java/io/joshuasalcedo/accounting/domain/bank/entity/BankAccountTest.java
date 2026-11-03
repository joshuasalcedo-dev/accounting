package io.joshuasalcedo.accounting.domain.bank.entity;

import io.joshuasalcedo.accounting.domain.CreatedEvent;
import io.joshuasalcedo.accounting.domain.UpdatedEvent;
import io.joshuasalcedo.accounting.domain.bank.BankAccountEvent;
import io.joshuasalcedo.accounting.domain.core.account.AccountId;
import io.joshuasalcedo.accounting.domain.core.account.ChartOfAccountsId;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The entity's own rules. Linking rules are tested in BankAccountServiceTest. */
class BankAccountTest {

    private static final ChartOfAccountsId CHART = ChartOfAccountsId.newId();
    private static final AccountId BDO = new AccountId("10210");

    @Test
    void holdsTheLinkAndTheDetails() {
        BankAccount bdo = BankAccount.create(CHART, BDO, " BDO Unibank ", "Makati - Ayala", "Joshua Salcedo", "1234");

        assertThat(bdo.isLinkedTo(CHART, BDO)).isTrue();
        assertThat(bdo.bankName()).isEqualTo("BDO Unibank");
        assertThat(bdo.branch()).contains("Makati - Ayala");
        assertThat(bdo.maskedNumber()).isEqualTo("**** 1234");
        assertThat(bdo).hasToString("BDO Unibank **** 1234");
        assertThat(BankAccount.create(CHART, BDO, "BPI", null, "J", "9876").branch()).isEmpty();
    }

    @Test
    void keepsOnlyTheLastFourDigits() {
        assertThatThrownBy(() -> BankAccount.create(CHART, BDO, "BDO", null, "J", "001234567890"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("last 4 digits")
                .hasMessageNotContaining("001234567890");
        assertThatThrownBy(() -> BankAccount.create(CHART, BDO, "BDO", null, "J", "12a4"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void requiresBankNameAndHolder() {
        assertThatThrownBy(() -> BankAccount.create(CHART, BDO, " ", null, "J", "1234"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> BankAccount.create(CHART, BDO, "BDO", null, "", "1234"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void detailsCanChangeButIdentityStays() {
        BankAccount bdo = BankAccount.create(CHART, BDO, "BDO", "Makati", "Joshua", "1234");
        BankAccountId id = bdo.id();
        bdo.pullEvents();

        bdo.changeDetails("BDO Unibank", null, "Swaswa Inc.");

        assertThat(bdo.id()).isEqualTo(id);
        assertThat(bdo.bankName()).isEqualTo("BDO Unibank");
        assertThat(bdo.branch()).isEmpty();
        assertThat(bdo.accountHolder()).isEqualTo("Swaswa Inc.");
        assertThat(bdo.pullEvents()).singleElement().isInstanceOfSatisfying(BankAccountEvent.BankAccountUpdated.class,
                e -> assertThat(e.snapshot().accountHolder()).isEqualTo("Swaswa Inc."));
    }

    @Test
    void recordsEventsWithASnapshotTakenAtThatMoment() {
        BankAccount bdo = BankAccount.create(CHART, BDO, "BDO", "Makati", "Joshua", "1234");
        bdo.changeDetails("BDO", " Makati ", "Joshua"); // nothing really changed: no event
        bdo.changeDetails("BDO Unibank", "Makati", "Joshua");

        var events = bdo.pullEvents();
        assertThat(events).hasExactlyElementsOfTypes(BankAccountEvent.BankAccountCreated.class,
                BankAccountEvent.BankAccountUpdated.class);
        assertThat(((BankAccountEvent.BankAccountCreated) events.getFirst()).snapshot().bankName()).isEqualTo("BDO");
        assertThat(events.getFirst()).isInstanceOf(CreatedEvent.class);
        assertThat(events.get(1)).isInstanceOf(UpdatedEvent.class);
    }

    @Test
    void anInvalidChangeChangesNothing() {
        BankAccount bdo = BankAccount.create(CHART, BDO, "BDO", "Makati", "Joshua", "1234");
        bdo.pullEvents();

        assertThatThrownBy(() -> bdo.changeDetails("BDO Unibank", null, " ")).isInstanceOf(IllegalArgumentException.class);

        assertThat(bdo.bankName()).isEqualTo("BDO");
        assertThat(bdo.branch()).contains("Makati");
        assertThat(bdo.pullEvents()).isEmpty();
    }

    @Test
    void restoringRecordsNoEvents() {
        BankAccount bdo = BankAccount.create(CHART, BDO, "BDO", "Makati", "Joshua", "1234");

        assertThat(BankAccount.restore(bdo.snapshot()).pullEvents()).isEmpty();
    }

    @Test
    void twoBankAccountsAreEqualOnlyByTheirId() {
        BankAccount first = BankAccount.create(CHART, BDO, "BDO", null, "J", "1234");
        BankAccount second = BankAccount.create(CHART, BDO, "BDO", null, "J", "1234");

        assertThat(first).isNotEqualTo(second).isEqualTo(first);
    }
}
