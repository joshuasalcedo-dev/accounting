package io.joshuasalcedo.accounting.domain.core.journal;

import io.joshuasalcedo.accounting.domain.core.money.FiatCurrency;
import io.joshuasalcedo.accounting.domain.core.TransactionId;
import io.joshuasalcedo.accounting.domain.core.account.Account;
import io.joshuasalcedo.accounting.domain.core.account.AccountId;
import io.joshuasalcedo.accounting.domain.core.account.ChartOfAccounts;
import io.joshuasalcedo.accounting.domain.core.account.DetailType;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class JournalEntryTest {

    private static final FiatCurrency PHP = FiatCurrency.PHP;
    private static final LocalDate DATE = LocalDate.of(2026, 11, 3);

    private final Account cash = Account.create(new AccountId("10100"), DetailType.CashAndCashEquivalents.CASH_ON_HAND, PHP);
    private final Account sales = Account.create(new AccountId("40000"), DetailType.Income.SALES_RETAIL, PHP);
    private final ChartOfAccounts chart = ChartOfAccounts.create(PHP);

    {
        chart.add(cash);
        chart.add(sales);
    }

    @Test
    void postsABalancedEntryAndRecordsAnEvent() {
        TransactionId transaction = TransactionId.newId();
        JournalEntry entry = JournalEntry.create(chart, DATE, "Cash sale", transaction)
                .debit(cash, new BigDecimal("1000.00"))
                .credit(sales, new BigDecimal("1000"));

        entry.post(chart);

        assertThat(entry.status()).isEqualTo(JournalEntry.Status.POSTED);
        assertThat(entry.totalDebits()).isEqualByComparingTo("1000");
        assertThat(entry.currency()).isEqualTo(PHP);
        assertThat(entry.transactionId()).contains(transaction);
        assertThat(entry.pullEvents()).singleElement().isInstanceOf(JournalEvent.EntryPosted.class);
    }

    @Test
    void refusesToPostAnUnbalancedEntry() {
        JournalEntry entry = JournalEntry.create(chart, DATE, "Wrong")
                .debit(cash, new BigDecimal("1000"))
                .credit(sales, new BigDecimal("999"));

        assertThatThrownBy(() -> entry.post(chart)).isInstanceOf(IllegalStateException.class).hasMessageContaining("Not balanced");
        assertThat(entry.status()).isEqualTo(JournalEntry.Status.DRAFT);
    }

    @Test
    void refusesToPostASingleLine() {
        JournalEntry entry = JournalEntry.create(chart, DATE, "One line").debit(cash, BigDecimal.ONE);

        assertThatThrownBy(() -> entry.post(chart)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void cannotChangeAPostedEntry() {
        JournalEntry entry = JournalEntry.create(chart, DATE, "Sale").debit(cash, BigDecimal.TEN).credit(sales, BigDecimal.TEN);
        entry.post(chart);

        assertThatThrownBy(() -> entry.debit(cash, BigDecimal.ONE)).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> entry.post(chart)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void rejectsBadLines() {
        JournalEntry entry = JournalEntry.create(chart, DATE, "x");
        Account usdBank = Account.create(new AccountId("10220"), DetailType.CashAndCashEquivalents.SAVINGS, FiatCurrency.USD);
        entry.debit(cash, BigDecimal.ONE);

        assertThatThrownBy(() -> entry.credit(sales, new BigDecimal("-5"))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> entry.credit(sales, new BigDecimal("1.005"))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> entry.credit(usdBank, BigDecimal.ONE))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("USD");
        assertThatThrownBy(() -> entry.credit(sales.deactivated(), BigDecimal.ONE))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("inactive");
    }

    @Test
    void carriesAnOptionalReferenceIdIntoThePostedEvent() {
        JournalEntry entry = JournalEntry.create(chart, DATE, "Invoice sale")
                .withReference("  INV-0001 ")
                .debit(cash, BigDecimal.TEN)
                .credit(sales, BigDecimal.TEN);
        entry.post(chart);

        assertThat(entry.referenceId()).contains("INV-0001");
        assertThat(entry.pullEvents()).singleElement()
                .isInstanceOfSatisfying(JournalEvent.EntryPosted.class,
                        e -> assertThat(e.referenceId()).isEqualTo("INV-0001"));
        assertThat(JournalEntry.create(chart, DATE, "No reference").referenceId()).isEmpty();
    }

    @Test
    void rejectsABadReferenceIdOrALateOne() {
        assertThatThrownBy(() -> JournalEntry.create(chart, DATE, "x").withReference("  "))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> JournalEntry.create(chart, DATE, "x").withReference("R".repeat(101)))
                .isInstanceOf(IllegalArgumentException.class);

        JournalEntry posted = JournalEntry.create(chart, DATE, "Sale").debit(cash, BigDecimal.TEN).credit(sales, BigDecimal.TEN);
        posted.post(chart);
        assertThatThrownBy(() -> posted.withReference("INV-0002")).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void entriesWithoutATransactionAreAllowed() {
        JournalEntry adjustment = JournalEntry.create(chart, DATE, "Depreciation adjustment");

        assertThat(adjustment.transactionId()).isEmpty();
    }
}
