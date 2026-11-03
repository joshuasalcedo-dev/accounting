package io.joshuasalcedo.accounting.domain.core.service;

import io.joshuasalcedo.accounting.domain.core.account.DefaultChartOfAccounts;
import io.joshuasalcedo.accounting.domain.core.account.Account;
import io.joshuasalcedo.accounting.domain.core.account.AccountId;
import io.joshuasalcedo.accounting.domain.core.account.ChartOfAccounts;
import io.joshuasalcedo.accounting.domain.core.account.DetailType;
import io.joshuasalcedo.accounting.domain.core.journal.JournalEntry;
import io.joshuasalcedo.accounting.domain.core.ledger.Ledger;
import io.joshuasalcedo.accounting.domain.core.money.ExchangeRate;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import static io.joshuasalcedo.accounting.domain.core.money.FiatCurrency.PHP;
import static io.joshuasalcedo.accounting.domain.core.money.FiatCurrency.USD;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The services work on the objects and lookups they are given. A list stands in for storage. */
class CoreServicesTest {

    private static final LocalDate NOV_3 = LocalDate.of(2026, 11, 3);
    private static final LocalDate NOV_10 = LocalDate.of(2026, 11, 10);
    private static final AccountId CASH = new AccountId("10100");
    private static final AccountId SUPPLIES = new AccountId("61100");
    private static final AccountId SALES = new AccountId("40000");
    private static final AccountId USD_SAVINGS = new AccountId("10300");

    private final ChartOfAccountsService chartService = new ChartOfAccountsService();
    private final JournalService journalService = new JournalService();
    private final List<JournalEntry> saved = new ArrayList<>();
    private final ReferenceLookup sameReference = (chartId, ref) -> saved.stream()
            .filter(e -> e.chartId().equals(chartId) && e.referenceId().filter(ref::equals).isPresent())
            .toList();
    private ChartOfAccounts chart;

    @BeforeEach
    void setUp() {
        chart = DefaultChartOfAccounts.create(PHP);
        chart.enableCurrency(USD);
        chart.add(Account.create(USD_SAVINGS, DetailType.CashAndCashEquivalents.SAVINGS, "USD Savings", USD));
    }

    // ---- JournalService

    @Test
    void postsAnEntryWithANewReference() {
        JournalEntry sale = sale("OR-0001", "500");

        journalService.post(chart, sale, sameReference);

        assertThat(sale.status()).isEqualTo(JournalEntry.Status.POSTED);
    }

    @Test
    void refusesAReferenceAlreadyUsedByALiveEntry() {
        save(post(sale("OR-0001", "500")));
        JournalEntry duplicate = sale("OR-0001", "500");

        assertThatThrownBy(() -> journalService.post(chart, duplicate, sameReference))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("OR-0001 is already used");
        assertThat(duplicate.status()).isEqualTo(JournalEntry.Status.DRAFT);
    }

    @Test
    void aVoidedEntrysReferenceCanBeUsedAgain() {
        JournalEntry wrong = save(post(sale("OR-0001", "500")));
        JournalService.Voided voided = journalService.voidEntry(chart, wrong, NOV_10, "Wrong amount", EntryLock.none());
        saved.add(voided.reversal());

        JournalEntry corrected = sale("OR-0001", "550");
        journalService.post(chart, corrected, sameReference);

        assertThat(voided.toSave()).containsExactly(wrong, voided.reversal());
        assertThat(corrected.status()).isEqualTo(JournalEntry.Status.POSTED);
    }

    @Test
    void theSameReferenceInAnotherBusinessIsFine() {
        ChartOfAccounts otherBooks = DefaultChartOfAccounts.create(PHP);
        JournalEntry theirs = JournalEntry.create(otherBooks, NOV_3, "Their sale").withReference("OR-0001")
                .debit(otherBooks.find(CASH).orElseThrow(), BigDecimal.TEN)
                .credit(otherBooks.find(SALES).orElseThrow(), BigDecimal.TEN);
        theirs.post(otherBooks);
        saved.add(theirs);

        journalService.post(chart, sale("OR-0001", "500"), sameReference);
    }

    // ---- ChartOfAccountsService

    @Test
    void deactivatesAnAccountWithNothingInIt() {
        chartService.deactivate(chart, SUPPLIES, NOV_10, ledger()::balance, ledger()::foreignBalance);

        assertThat(chart.find(SUPPLIES).orElseThrow().isActive()).isFalse();
    }

    @Test
    void refusesToDeactivateAnAccountThatStillHoldsMoney() {
        save(post(sale(null, "500")));
        Ledger ledger = ledger();

        assertThatThrownBy(() -> chartService.deactivate(chart, CASH, NOV_10, ledger::balance, ledger::foreignBalance))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("still holds 500 PHP");
        assertThat(chart.find(CASH).orElseThrow().isActive()).isTrue();
    }

    @Test
    void refusesToDeactivateAForeignAccountThatStillHoldsUnits() {
        JournalEntry deposit = JournalEntry.create(chart, NOV_3, "Dollar deposit")
                .debit(chart.find(USD_SAVINGS).orElseThrow(), new BigDecimal("100"), ExchangeRate.of(USD, PHP, "56", NOV_3))
                .credit(chart.find(new AccountId("30000")).orElseThrow(), new BigDecimal("5600"));
        save(post(deposit));
        Ledger ledger = ledger();

        assertThatThrownBy(() -> chartService.deactivate(chart, USD_SAVINGS, NOV_10, ledger::balance, ledger::foreignBalance))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("100 USD");
    }

    @Test
    void removesOnlyAnAccountThatWasNeverPostedTo() {
        save(post(sale(null, "500")));
        Ledger ledger = ledger();

        assertThatThrownBy(() -> chartService.remove(chart, CASH, (chartId, id) -> !ledger.hasPostings(id)))
                .isInstanceOf(IllegalStateException.class);
        chartService.remove(chart, SUPPLIES, (chartId, id) -> !ledger.hasPostings(id));

        assertThat(chart.find(CASH)).isPresent();
        assertThat(chart.find(SUPPLIES)).isEmpty();
    }

    // ---- helpers

    private JournalEntry sale(String reference, String amount) {
        JournalEntry entry = JournalEntry.create(chart, NOV_3, "Cash sale");
        if (reference != null) entry.withReference(reference);
        return entry.debit(chart.find(CASH).orElseThrow(), new BigDecimal(amount))
                .credit(chart.find(SALES).orElseThrow(), new BigDecimal(amount));
    }

    private JournalEntry post(JournalEntry entry) {
        entry.post(chart);
        return entry;
    }

    private JournalEntry save(JournalEntry entry) {
        saved.add(entry);
        return entry;
    }

    private Ledger ledger() {
        return new Ledger(chart, saved);
    }
}
