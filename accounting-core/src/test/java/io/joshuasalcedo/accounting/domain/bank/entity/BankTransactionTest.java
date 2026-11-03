package io.joshuasalcedo.accounting.domain.bank.entity;

import io.joshuasalcedo.accounting.domain.bank.BankTransactionEvent;
import io.joshuasalcedo.accounting.domain.core.account.AccountId;
import io.joshuasalcedo.accounting.domain.core.account.ChartOfAccountsId;
import io.joshuasalcedo.accounting.domain.core.journal.JournalEntryId;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;

import static io.joshuasalcedo.accounting.domain.core.money.FiatCurrency.PHP;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The review steps: for review, then added, matched or excluded, and undo. */
class BankTransactionTest {

    private static final LocalDate DAY = LocalDate.of(2026, 11, 3);
    private final BankAccount bdo = BankAccount.create(ChartOfAccountsId.newId(), new AccountId("10200"),
            "BDO", null, "Joshua Salcedo", "1234");

    @Test
    void startsWaitingForReview() {
        BankTransaction grab = grab();

        assertThat(grab.status()).isEqualTo(BankTransaction.Status.FOR_REVIEW);
        assertThat(grab.entryId()).isEmpty();
        assertThat(grab.isMoneyOut()).isTrue();
    }

    @Test
    void canBeAddedAsANewEntry() {
        BankTransaction grab = grab();
        grab.pullEvents();
        JournalEntryId entry = JournalEntryId.newId();

        grab.markAdded(entry);

        assertThat(grab.status()).isEqualTo(BankTransaction.Status.ADDED);
        assertThat(grab.entryId()).contains(entry);
        assertThat(grab.pullEvents()).singleElement().isInstanceOf(BankTransactionEvent.BankTransactionAdded.class);
    }

    @Test
    void canBeMatchedToAnExistingEntry() {
        BankTransaction grab = grab();
        JournalEntryId existing = JournalEntryId.newId();

        grab.markMatched(existing);

        assertThat(grab.status()).isEqualTo(BankTransaction.Status.MATCHED);
        assertThat(grab.entryId()).contains(existing);
    }

    @Test
    void canBeExcludedWithAReason() {
        BankTransaction grab = grab();

        assertThatThrownBy(() -> grab.exclude(" ")).isInstanceOf(IllegalArgumentException.class);
        grab.exclude("Personal ride");

        assertThat(grab.status()).isEqualTo(BankTransaction.Status.EXCLUDED);
        assertThat(grab.excludedReason()).contains("Personal ride");
    }

    @Test
    void isReviewedOnlyOnceUntilReopened() {
        BankTransaction grab = grab();
        JournalEntryId entry = JournalEntryId.newId();
        grab.markAdded(entry);

        assertThatThrownBy(() -> grab.markMatched(JournalEntryId.newId()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("reopen it first");
        assertThatThrownBy(() -> grab.exclude("x")).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void reopeningUndoesTheReviewAndNamesTheEntryToVoid() {
        BankTransaction grab = grab();
        JournalEntryId entry = JournalEntryId.newId();
        grab.markAdded(entry);
        grab.pullEvents();

        grab.reopen();

        assertThat(grab.status()).isEqualTo(BankTransaction.Status.FOR_REVIEW);
        assertThat(grab.entryId()).isEmpty();
        assertThat(grab.pullEvents()).singleElement()
                .isInstanceOfSatisfying(BankTransactionEvent.BankTransactionReopened.class, e -> {
                    assertThat(e.previousStatus()).isEqualTo(BankTransaction.Status.ADDED);
                    assertThat(e.previousEntryId()).isEqualTo(entry);
                });
        assertThatThrownBy(grab::reopen).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void restoresInEveryStateWithoutEvents() {
        BankTransaction forReview = grab();
        BankTransaction added = grab();
        added.markAdded(JournalEntryId.newId());
        BankTransaction excluded = grab();
        excluded.exclude("Duplicate");

        for (BankTransaction original : new BankTransaction[]{forReview, added, excluded}) {
            BankTransaction restored = BankTransaction.restore(original.snapshot());
            assertThat(restored.snapshot()).isEqualTo(original.snapshot());
            assertThat(restored).isEqualTo(original);
            assertThat(restored.pullEvents()).isEmpty();
        }
    }

    @Test
    void refusesAStoredStateThatDoesNotFit() {
        BankTransaction.Snapshot s = grab().snapshot();

        assertThatThrownBy(() -> BankTransaction.restore(new BankTransaction.Snapshot(s.id(), s.chartId(),
                s.bankAccountId(), s.date(), s.amount(), s.currency(), s.description(), s.bankReference(),
                s.importKey(), BankTransaction.Status.ADDED, null, null, 0)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private BankTransaction grab() {
        return BankTransaction.imported(bdo, PHP, DAY, new BigDecimal("-1200.00"), " GRAB*RIDE MANILA ", null, "fp:test");
    }
}
