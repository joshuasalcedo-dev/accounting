package io.joshuasalcedo.accounting.domain.core;

import io.joshuasalcedo.accounting.domain.core.account.DefaultChartOfAccounts;
import io.joshuasalcedo.accounting.domain.bank.entity.BankAccount;
import io.joshuasalcedo.accounting.domain.core.account.Account;
import io.joshuasalcedo.accounting.domain.core.account.AccountDetails;
import io.joshuasalcedo.accounting.domain.core.account.AccountId;
import io.joshuasalcedo.accounting.domain.core.account.ChartOfAccounts;
import io.joshuasalcedo.accounting.domain.core.account.DetailType;
import io.joshuasalcedo.accounting.domain.core.journal.JournalEntry;
import io.joshuasalcedo.accounting.domain.core.journal.JournalLine;
import io.joshuasalcedo.accounting.domain.core.money.CryptoCoin;
import io.joshuasalcedo.accounting.domain.core.money.ExchangeRate;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import static io.joshuasalcedo.accounting.domain.core.money.FiatCurrency.PHP;
import static io.joshuasalcedo.accounting.domain.core.money.FiatCurrency.USD;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Saving a snapshot and restoring it gives back the same thing, without events. */
class RestoreTest {

    private static final LocalDate DAY = LocalDate.of(2026, 11, 3);
    private static final AccountId BANK = new AccountId("10200");
    private static final AccountId BDO = new AccountId("10210");

    @Test
    void aChartRestoresWithItsAccountsCurrenciesAndClosedPeriod() {
        ChartOfAccounts chart = DefaultChartOfAccounts.create(PHP);
        chart.enableCurrency(USD);
        chart.enableCurrency(CryptoCoin.BTC);
        chart.addUnder(BANK, Account.create(BDO, DetailType.CashAndCashEquivalents.SAVINGS, "BDO Savings", PHP));
        chart.deactivate(new AccountId("12400"));
        chart.closeBooksThrough(DAY.minusDays(3));

        ChartOfAccounts restored = ChartOfAccounts.restore(chart.snapshot());

        assertThat(restored.id()).isEqualTo(chart.id());
        assertThat(restored.baseCurrency()).isEqualTo(PHP);
        assertThat(restored.currencies()).containsExactly(PHP, USD, CryptoCoin.BTC);
        assertThat(restored.closedThrough()).contains(DAY.minusDays(3));
        assertThat(restored.accounts()).hasSameSizeAs(chart.accounts());
        assertThat(restored.find(BDO).orElseThrow().parentId()).contains(BANK);
        assertThat(restored.find(new AccountId("12400")).orElseThrow().isActive()).isFalse();
        assertThat(restored.pullEvents()).isEmpty();
    }

    @Test
    void aStoredChartThatBreaksTheRulesIsRefused() {
        ChartOfAccounts chart = ChartOfAccounts.create(PHP);
        Account usdOrphan = Account.restore(new AccountId("10220"),
                AccountDetails.of(DetailType.CashAndCashEquivalents.SAVINGS), "USD", USD, true, null);
        Account missingParent = Account.restore(BDO,
                AccountDetails.of(DetailType.CashAndCashEquivalents.SAVINGS), "BDO", PHP, true, BANK);

        assertThatThrownBy(() -> ChartOfAccounts.restore(new ChartOfAccounts.Snapshot(
                chart.id(), PHP, chart.currencies(), List.of(usdOrphan), null, 0)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("not enabled");
        assertThatThrownBy(() -> ChartOfAccounts.restore(new ChartOfAccounts.Snapshot(
                chart.id(), PHP, chart.currencies(), List.of(missingParent), null, 0)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("not in the chart");
    }

    @Test
    void journalEntriesRestoreInEveryState() {
        ChartOfAccounts chart = DefaultChartOfAccounts.create(PHP);
        chart.enableCurrency(USD);
        chart.add(Account.create(new AccountId("10300"), DetailType.CashAndCashEquivalents.SAVINGS, "USD Savings", USD));
        Account usd = chart.find(new AccountId("10300")).orElseThrow();
        Account equity = chart.find(new AccountId("30000")).orElseThrow();

        JournalEntry draft = JournalEntry.create(chart, DAY, "Draft").debit(equity, BigDecimal.ONE);
        JournalEntry posted = JournalEntry.create(chart, DAY, "Deposit", TransactionId.newId())
                .withReference("DEP-1")
                .debit(usd, new BigDecimal("100"), ExchangeRate.of(USD, PHP, "56", DAY))
                .credit(equity, new BigDecimal("5600"));
        posted.post(chart);
        JournalEntry voided = JournalEntry.create(chart, DAY, "Mistake")
                .debit(usd, new BigDecimal("1"), ExchangeRate.of(USD, PHP, "56", DAY))
                .credit(equity, new BigDecimal("56"));
        voided.post(chart);
        JournalEntry reversal = voided.voidEntry(chart, DAY, "Typo");

        for (JournalEntry original : List.of(draft, posted, voided, reversal)) {
            JournalEntry restored = JournalEntry.restore(original.snapshot());
            assertThat(restored.snapshot()).isEqualTo(original.snapshot());
            assertThat(restored.pullEvents()).isEmpty();
        }
        // a restored draft can still be finished and posted
        JournalEntry restoredDraft = JournalEntry.restore(draft.snapshot());
        restoredDraft.credit(chart.find(new AccountId("40000")).orElseThrow(), BigDecimal.ONE).post(chart);
        assertThat(restoredDraft.status()).isEqualTo(JournalEntry.Status.POSTED);
    }

    @Test
    void aStoredEntryThatDoesNotBalanceIsRefused() {
        ChartOfAccounts chart = DefaultChartOfAccounts.create(PHP);
        JournalEntry entry = JournalEntry.create(chart, DAY, "Sale")
                .debit(chart.find(new AccountId("10100")).orElseThrow(), BigDecimal.TEN)
                .credit(chart.find(new AccountId("40000")).orElseThrow(), BigDecimal.TEN);
        entry.post(chart);
        JournalEntry.Snapshot s = entry.snapshot();
        List<JournalLine> tampered = new ArrayList<>(s.lines());
        tampered.set(1, JournalLine.credit(new AccountId("40000"), BigDecimal.ONE));

        assertThatThrownBy(() -> JournalEntry.restore(new JournalEntry.Snapshot(s.id(), s.chartId(), s.date(), s.description(),
                s.currency(), s.transactionId(), s.referenceId(), tampered, s.status(), s.reversalOf(), s.reversedBy(), s.version())))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("does not balance");
    }

    @Test
    void bankAccountsRestore() {
        ChartOfAccounts chart = DefaultChartOfAccounts.create(PHP);
        BankAccount bdo = BankAccount.create(chart.id(), BANK, "BDO Unibank", "Makati", "Joshua Salcedo", "1234");

        BankAccount restored = BankAccount.restore(bdo.snapshot());

        assertThat(restored).isEqualTo(bdo);
        assertThat(restored.snapshot()).isEqualTo(bdo.snapshot());
    }
}
