package io.joshuasalcedo.accounting.domain.core;

import io.joshuasalcedo.accounting.domain.DomainClock;
import io.joshuasalcedo.accounting.domain.bank.entity.BankAccount;
import io.joshuasalcedo.accounting.domain.core.account.Account;
import io.joshuasalcedo.accounting.domain.core.account.AccountDetails;
import io.joshuasalcedo.accounting.domain.core.account.AccountId;
import io.joshuasalcedo.accounting.domain.core.account.ChartOfAccounts;
import io.joshuasalcedo.accounting.domain.core.account.ChartOfAccountsEvent;
import io.joshuasalcedo.accounting.domain.core.account.DefaultChartOfAccounts;
import io.joshuasalcedo.accounting.domain.core.account.DetailType;
import io.joshuasalcedo.accounting.domain.core.journal.JournalEntry;
import io.joshuasalcedo.accounting.domain.core.ledger.Ledger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Set;

import static io.joshuasalcedo.accounting.domain.core.money.FiatCurrency.PHP;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The fixes for gaps that could make the books wrong or break storage. */
class CorrectnessTest {

    private static final LocalDate DAY = LocalDate.of(2026, 11, 3);
    private static final AccountId CASH = new AccountId("10100");
    private static final AccountId BANK = new AccountId("10200");
    private static final AccountId BDO = new AccountId("10210");
    private static final AccountId SALES = new AccountId("40000");

    private ChartOfAccounts chart;

    @BeforeEach
    void setUp() {
        chart = DefaultChartOfAccounts.create(PHP);
    }

    @AfterEach
    void resetClock() {
        DomainClock.reset();
    }

    // ---- 1. an entry given to the ledger twice would be counted twice

    @Test
    void theLedgerRefusesTheSameEntryTwice() {
        JournalEntry sale = postedSale("100");

        assertThatThrownBy(() -> new Ledger(chart, List.of(sale, sale)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("given twice");
    }

    @Test
    void theLedgerRefusesTwoLoadedCopiesOfTheSameEntry() {
        JournalEntry sale = postedSale("100");
        JournalEntry loadedAgain = JournalEntry.restore(sale.snapshot());

        assertThatThrownBy(() -> new Ledger(chart, List.of(sale, loadedAgain)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("given twice");
    }

    // ---- 2. no active account under an inactive parent

    @Test
    void cannotAddAnActiveAccountUnderAnInactiveParent() {
        chart.deactivate(BANK);

        assertThatThrownBy(() -> chart.addUnder(BANK,
                Account.create(BDO, DetailType.CashAndCashEquivalents.SAVINGS, "BDO Savings", PHP)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("inactive");
    }

    @Test
    void cannotReactivateAChildWhileItsParentIsInactive() {
        chart.addUnder(BANK, Account.create(BDO, DetailType.CashAndCashEquivalents.SAVINGS, "BDO Savings", PHP));
        chart.deactivate(BDO);
        chart.deactivate(BANK);

        assertThatThrownBy(() -> chart.reactivate(BDO))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("reactivate the parent first");

        chart.reactivate(BANK);
        chart.reactivate(BDO);
        assertThat(chart.find(BDO).orElseThrow().isActive()).isTrue();
    }

    @Test
    void aStoredActiveChildUnderAnInactiveParentIsRefused() {
        Account inactiveParent = Account.restore(BANK,
                AccountDetails.of(DetailType.CashAndCashEquivalents.CASH_AND_CASH_EQUIVALENTS), "Bank", PHP, false, null);
        Account activeChild = Account.restore(BDO,
                AccountDetails.of(DetailType.CashAndCashEquivalents.SAVINGS), "BDO", PHP, true, BANK);

        assertThatThrownBy(() -> ChartOfAccounts.restore(new ChartOfAccounts.Snapshot(
                chart.id(), PHP, Set.of(PHP), List.of(inactiveParent, activeChild), null, 0)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("active under inactive parent");
    }

    // ---- 3. a general ledger from the start of time

    @Test
    void aGeneralLedgerFromTheStartOfTimeWorks() {
        Ledger ledger = new Ledger(chart, List.of(postedSale("100")));

        var everything = ledger.generalLedger(LocalDate.MIN, DAY);

        assertThat(everything.accounts()).allSatisfy(a -> assertThat(a.openingBalance()).isEqualByComparingTo("0"));
        assertThat(everything.accounts()).hasSize(2);
    }

    // ---- 4. aggregates are equal by id

    @Test
    void twoLoadedCopiesOfTheSameAggregateAreEqual() {
        JournalEntry sale = postedSale("100");
        BankAccount bdo = BankAccount.create(chart.id(), BANK, "BDO", null, "Joshua", "1234");

        assertThat(JournalEntry.restore(sale.snapshot())).isEqualTo(sale).hasSameHashCodeAs(sale);
        assertThat(ChartOfAccounts.restore(chart.snapshot())).isEqualTo(chart);
        assertThat(BankAccount.restore(bdo.snapshot())).isEqualTo(bdo);
        assertThat(postedSale("100")).isNotEqualTo(sale);
    }

    // ---- 5. the stored version travels with the snapshot

    @Test
    void newAggregatesStartAtVersionZeroAndRestoredOnesKeepTheirVersion() {
        JournalEntry sale = postedSale("100");
        assertThat(sale.version()).isZero();
        assertThat(chart.version()).isZero();

        JournalEntry.Snapshot s = sale.snapshot();
        JournalEntry storedAtVersion7 = JournalEntry.restore(new JournalEntry.Snapshot(s.id(), s.chartId(), s.date(),
                s.description(), s.currency(), s.transactionId(), s.referenceId(), s.lines(), s.status(),
                s.reversalOf(), s.reversedBy(), 7));

        assertThat(storedAtVersion7.version()).isEqualTo(7);
        assertThat(storedAtVersion7.snapshot().version()).isEqualTo(7);
        assertThat(ChartOfAccounts.restore(chart.snapshot()).version()).isZero();
        assertThatThrownBy(() -> JournalEntry.restore(new JournalEntry.Snapshot(s.id(), s.chartId(), s.date(),
                s.description(), s.currency(), s.transactionId(), s.referenceId(), s.lines(), s.status(),
                s.reversalOf(), s.reversedBy(), -1)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    // ---- 6. event times come from a clock tests can control

    @Test
    void eventTimesComeFromTheDomainClock() {
        Instant fixed = Instant.parse("2026-11-03T09:00:00Z");
        DomainClock.use(Clock.fixed(fixed, ZoneOffset.UTC));
        chart.pullEvents();

        chart.closeBooksThrough(DAY.minusDays(30));

        assertThat(chart.pullEvents()).singleElement()
                .isInstanceOfSatisfying(ChartOfAccountsEvent.BooksClosed.class,
                        e -> assertThat(e.occurredAt()).isEqualTo(fixed));
    }

    private JournalEntry postedSale(String amount) {
        JournalEntry sale = JournalEntry.create(chart, DAY, "Cash sale")
                .debit(chart.find(CASH).orElseThrow(), new BigDecimal(amount))
                .credit(chart.find(SALES).orElseThrow(), new BigDecimal(amount));
        sale.post(chart);
        return sale;
    }
}
