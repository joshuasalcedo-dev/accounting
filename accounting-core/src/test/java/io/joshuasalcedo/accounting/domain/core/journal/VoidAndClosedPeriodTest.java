package io.joshuasalcedo.accounting.domain.core.journal;

import io.joshuasalcedo.accounting.domain.core.account.DefaultChartOfAccounts;
import io.joshuasalcedo.accounting.domain.Side;
import io.joshuasalcedo.accounting.domain.core.account.Account;
import io.joshuasalcedo.accounting.domain.core.account.AccountId;
import io.joshuasalcedo.accounting.domain.core.account.ChartOfAccounts;
import io.joshuasalcedo.accounting.domain.core.account.ChartOfAccountsEvent;
import io.joshuasalcedo.accounting.domain.core.ledger.Ledger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static io.joshuasalcedo.accounting.domain.core.money.FiatCurrency.PHP;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class VoidAndClosedPeriodTest {

    private static final LocalDate OCT_31 = LocalDate.of(2026, 10, 31);
    private static final LocalDate NOV_3 = LocalDate.of(2026, 11, 3);
    private static final LocalDate NOV_10 = LocalDate.of(2026, 11, 10);
    private static final AccountId CASH = new AccountId("10100");
    private static final AccountId SALES = new AccountId("40000");

    private ChartOfAccounts chart;

    @BeforeEach
    void setUp() {
        chart = DefaultChartOfAccounts.create(PHP);
        chart.pullEvents();
    }

    // ---- voiding

    @Test
    void voidingPostsAMirrorImageAndKeepsBothOnTheBooks() {
        JournalEntry sale = sale(NOV_3, "500").withReference("OR-0042");
        sale.post(chart);
        sale.pullEvents();

        JournalEntry reversal = sale.voidEntry(chart, NOV_10, "Wrong amount");

        assertThat(sale.status()).isEqualTo(JournalEntry.Status.VOIDED);
        assertThat(sale.reversedBy()).contains(reversal.id());
        assertThat(reversal.status()).isEqualTo(JournalEntry.Status.POSTED);
        assertThat(reversal.reversalOf()).contains(sale.id());
        assertThat(reversal.referenceId()).contains("OR-0042");
        assertThat(reversal.description()).isEqualTo("Reversal of Cash sale (Wrong amount)");
        assertThat(reversal.lines()).extracting(JournalLine::side).containsExactly(Side.CREDIT, Side.DEBIT);

        assertThat(sale.pullEvents()).singleElement().isInstanceOfSatisfying(JournalEvent.EntryVoided.class,
                e -> assertThat(e.reversalId()).isEqualTo(reversal.id()));
        assertThat(reversal.pullEvents()).singleElement().isInstanceOfSatisfying(JournalEvent.EntryPosted.class,
                e -> assertThat(e.reversalOf()).isEqualTo(sale.id()));

        Ledger ledger = new Ledger(chart, List.of(sale, reversal));
        assertThat(ledger.balance(CASH, NOV_10)).isEqualByComparingTo("0");
        assertThat(ledger.balance(CASH, NOV_3)).isEqualByComparingTo("500");
        assertThat(ledger.postings(CASH)).hasSize(2);
    }

    @Test
    void onlyAPostedEntryCanBeVoidedOnceWithAReason() {
        JournalEntry draft = sale(NOV_3, "500");
        assertThatThrownBy(() -> draft.voidEntry(chart, NOV_10, "x")).isInstanceOf(IllegalStateException.class);

        draft.post(chart);
        assertThatThrownBy(() -> draft.voidEntry(chart, NOV_10, " ")).isInstanceOf(IllegalArgumentException.class);

        draft.voidEntry(chart, NOV_10, "Duplicate");
        assertThatThrownBy(() -> draft.voidEntry(chart, NOV_10, "Again"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("VOIDED");
    }

    @Test
    void anEntryOnANowInactiveAccountCanStillBeVoided() {
        JournalEntry sale = sale(NOV_3, "500");
        sale.post(chart);
        chart.deactivate(SALES);

        JournalEntry reversal = sale.voidEntry(chart, NOV_10, "Account retired");

        assertThat(reversal.status()).isEqualTo(JournalEntry.Status.POSTED);
    }

    // ---- posting checks against the chart

    @Test
    void postingChecksTheAccountsAgainstTheChartAsItIsNow() {
        JournalEntry sale = sale(NOV_3, "500"); // built while both accounts were active
        chart.deactivate(SALES);

        assertThatThrownBy(() -> sale.post(chart))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("inactive");
    }

    @Test
    void anEntryCanOnlyBePostedToItsOwnBooks() {
        ChartOfAccounts otherBooks = DefaultChartOfAccounts.create(PHP); // same account codes, other business

        assertThatThrownBy(() -> sale(NOV_3, "500").post(otherBooks))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("another set of books");
    }

    // ---- closed periods

    @Test
    void closedPeriodsCannotTakeNewEntries() {
        chart.closeBooksThrough(OCT_31);

        assertThat(chart.isClosed(OCT_31)).isTrue();
        assertThat(chart.isClosed(NOV_3)).isFalse();
        assertThatThrownBy(() -> sale(OCT_31, "500").post(chart))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("closed through 2026-10-31");
        JournalEntry november = sale(NOV_3, "500");
        november.post(chart);
        assertThat(november.status()).isEqualTo(JournalEntry.Status.POSTED);
    }

    @Test
    void anEntryInAClosedPeriodIsCorrectedByAReversalInAnOpenOne() {
        JournalEntry october = sale(OCT_31, "500");
        october.post(chart);
        chart.closeBooksThrough(OCT_31);

        assertThatThrownBy(() -> october.voidEntry(chart, OCT_31, "Wrong")).isInstanceOf(IllegalStateException.class);
        JournalEntry reversal = october.voidEntry(chart, NOV_3, "Wrong");
        assertThat(reversal.date()).isEqualTo(NOV_3);
    }

    @Test
    void booksCanBeClosedFurtherAndReopenedWithEvents() {
        chart.closeBooksThrough(OCT_31);
        assertThatThrownBy(() -> chart.closeBooksThrough(OCT_31.minusDays(5))).isInstanceOf(IllegalArgumentException.class);

        chart.closeBooksThrough(NOV_3);
        chart.reopenBooks(OCT_31);
        chart.reopenBooks(null);

        assertThat(chart.closedThrough()).isEmpty();
        assertThatThrownBy(() -> chart.reopenBooks(null)).isInstanceOf(IllegalStateException.class);
        assertThat(chart.pullEvents()).hasExactlyElementsOfTypes(
                ChartOfAccountsEvent.BooksClosed.class, ChartOfAccountsEvent.BooksClosed.class,
                ChartOfAccountsEvent.BooksReopened.class, ChartOfAccountsEvent.BooksReopened.class);
    }

    private JournalEntry sale(LocalDate date, String amount) {
        return JournalEntry.create(chart, date, "Cash sale")
                .debit(account(CASH), new BigDecimal(amount))
                .credit(account(SALES), new BigDecimal(amount));
    }

    private Account account(AccountId id) {
        return chart.find(id).orElseThrow();
    }
}
