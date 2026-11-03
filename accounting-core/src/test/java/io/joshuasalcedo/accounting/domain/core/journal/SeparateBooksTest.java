package io.joshuasalcedo.accounting.domain.core.journal;

import io.joshuasalcedo.accounting.domain.core.account.DefaultChartOfAccounts;
import io.joshuasalcedo.accounting.domain.core.account.Account;
import io.joshuasalcedo.accounting.domain.core.account.AccountId;
import io.joshuasalcedo.accounting.domain.core.account.ChartOfAccounts;
import io.joshuasalcedo.accounting.domain.core.ledger.Ledger;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static io.joshuasalcedo.accounting.domain.core.money.FiatCurrency.PHP;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Two businesses use the same default chart, so both have account 10100 and 40000. Their entries
 * must never mix, even though the account codes match.
 */
class SeparateBooksTest {

    private static final LocalDate DAY = LocalDate.of(2026, 11, 3);
    private static final AccountId CASH = new AccountId("10100");
    private static final AccountId SALES = new AccountId("40000");

    private final ChartOfAccounts shopA = DefaultChartOfAccounts.create(PHP);
    private final ChartOfAccounts shopB = DefaultChartOfAccounts.create(PHP);

    @Test
    void anEntryBelongsToTheChartItWasCreatedFor() {
        JournalEntry sale = sale(shopA, "100");

        assertThat(sale.chartId()).isEqualTo(shopA.id());
        assertThat(sale.currency()).isEqualTo(PHP);
    }

    @Test
    void anEntryCannotBePostedToAnotherBusinessesBooks() {
        JournalEntry saleOfA = sale(shopA, "100");

        assertThatThrownBy(() -> saleOfA.post(shopB))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("another set of books");
        assertThat(saleOfA.status()).isEqualTo(JournalEntry.Status.DRAFT);
    }

    @Test
    void aLedgerOnlyTakesItsOwnBooksEntries() {
        JournalEntry saleOfA = sale(shopA, "100");
        saleOfA.post(shopA);
        JournalEntry saleOfB = sale(shopB, "999");
        saleOfB.post(shopB);

        assertThatThrownBy(() -> new Ledger(shopA, List.of(saleOfA, saleOfB)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("another set of books");
        assertThat(new Ledger(shopA, List.of(saleOfA)).balance(CASH, DAY)).isEqualByComparingTo("100");
    }

    @Test
    void theReversalStaysInTheSameBooks() {
        JournalEntry sale = sale(shopA, "100");
        sale.post(shopA);

        JournalEntry reversal = sale.voidEntry(shopA, DAY, "Mistake");

        assertThat(reversal.chartId()).isEqualTo(shopA.id());
        assertThatThrownBy(() -> sale(shopA, "1").voidEntry(shopB, DAY, "x")).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void eventsAndSnapshotsCarryTheChart() {
        JournalEntry sale = sale(shopA, "100");
        sale.post(shopA);

        assertThat(sale.pullEvents()).singleElement()
                .isInstanceOfSatisfying(JournalEvent.EntryPosted.class, e -> assertThat(e.chartId()).isEqualTo(shopA.id()));
        assertThat(JournalEntry.restore(sale.snapshot()).chartId()).isEqualTo(shopA.id());
    }

    @Test
    void anEntryNeedsADescription() {
        assertThatThrownBy(() -> JournalEntry.create(shopA, DAY, "  "))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("description");
        assertThat(JournalEntry.create(shopA, DAY, "  Cash sale ").description()).isEqualTo("Cash sale");
    }

    private static JournalEntry sale(ChartOfAccounts chart, String amount) {
        Account cash = chart.find(CASH).orElseThrow();
        Account sales = chart.find(SALES).orElseThrow();
        return JournalEntry.create(chart, DAY, "Cash sale")
                .debit(cash, new BigDecimal(amount))
                .credit(sales, new BigDecimal(amount));
    }
}
