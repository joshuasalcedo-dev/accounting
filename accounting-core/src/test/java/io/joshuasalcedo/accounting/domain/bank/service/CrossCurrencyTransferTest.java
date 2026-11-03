package io.joshuasalcedo.accounting.domain.bank.service;

import io.joshuasalcedo.accounting.domain.Side;
import io.joshuasalcedo.accounting.domain.bank.entity.BankAccount;
import io.joshuasalcedo.accounting.domain.bank.entity.BankTransaction;
import io.joshuasalcedo.accounting.domain.core.account.Account;
import io.joshuasalcedo.accounting.domain.core.account.AccountId;
import io.joshuasalcedo.accounting.domain.core.account.ChartOfAccounts;
import io.joshuasalcedo.accounting.domain.TestCharts;
import io.joshuasalcedo.accounting.domain.core.account.DetailType;
import io.joshuasalcedo.accounting.domain.core.journal.JournalEntry;
import io.joshuasalcedo.accounting.domain.core.journal.JournalLine;
import io.joshuasalcedo.accounting.domain.core.ledger.Ledger;
import io.joshuasalcedo.accounting.domain.core.money.ExchangeRate;
import io.joshuasalcedo.accounting.domain.core.money.ExchangeRates;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import static io.joshuasalcedo.accounting.domain.core.money.FiatCurrency.PHP;
import static io.joshuasalcedo.accounting.domain.core.money.FiatCurrency.USD;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CrossCurrencyTransferTest {

    private static final LocalDate NOV_3 = LocalDate.of(2026, 11, 3);
    private static final AccountId CASH_IN_BANK = new AccountId("10200");
    private static final AccountId USD_SAVINGS = new AccountId("10300");
    private static final AccountId GCASH = new AccountId("10400");
    private static final AccountId FX = new AccountId("90100");
    private static final ExchangeRates USD_AT_56 = (from, to, date) -> Optional.of(ExchangeRate.of(from, to, "56", date));

    private final BankReviewService review = new BankReviewService();
    private ChartOfAccounts chart;
    private BankAccount bdo;
    private BankAccount dollars;
    private BankAccount gcash;

    @BeforeEach
    void setUp() {
        chart = TestCharts.general(PHP);
        chart.enableCurrency(USD);
        chart.add(Account.create(USD_SAVINGS, DetailType.CashAndCashEquivalents.SAVINGS, "USD Savings", USD));
        chart.add(Account.create(GCASH, DetailType.CashAndCashEquivalents.E_WALLET, "GCash", PHP));
        bdo = BankAccount.create(chart.id(), CASH_IN_BANK, "BDO", null, "Joshua Salcedo", "1234");
        dollars = BankAccount.create(chart.id(), USD_SAVINGS, "BDO Dollar", null, "Joshua Salcedo", "5678");
        gcash = BankAccount.create(chart.id(), GCASH, "GCash", null, "Joshua Salcedo", "0917");
    }

    @Test
    void buyingDollarsBooksTheBanksSpreadAsALoss() {
        BankTransaction pesosOut = BankTransaction.imported(bdo, PHP, NOV_3, new BigDecimal("-56500.00"), "BUY USD", null, "p1");

        JournalEntry entry = review.transfer(chart, bdo, pesosOut, dollars, new BigDecimal("1000.00"), FX, USD_AT_56)
                .entry().orElseThrow();

        assertThat(lineOn(entry, CASH_IN_BANK).side()).isEqualTo(Side.CREDIT);
        assertThat(lineOn(entry, CASH_IN_BANK).amount()).isEqualByComparingTo("56500.00");
        assertThat(lineOn(entry, USD_SAVINGS).side()).isEqualTo(Side.DEBIT);
        assertThat(lineOn(entry, USD_SAVINGS).foreignAmount().orElseThrow().amount()).isEqualByComparingTo("1000.00");
        assertThat(lineOn(entry, USD_SAVINGS).amount()).isEqualByComparingTo("56000.00");
        assertThat(lineOn(entry, FX).side()).isEqualTo(Side.DEBIT);
        assertThat(lineOn(entry, FX).amount()).isEqualByComparingTo("500.00");
        assertThat(pesosOut.status()).isEqualTo(BankTransaction.Status.ADDED);

        BankTransaction dollarsIn = BankTransaction.imported(dollars, USD, NOV_3, new BigDecimal("1000.00"), "FROM BDO", null, "u1");
        review.match(chart, dollars, dollarsIn, entry, entryId -> List.of(pesosOut));
        assertThat(dollarsIn.status()).isEqualTo(BankTransaction.Status.MATCHED);
        assertThat(new Ledger(chart, List.of(entry)).foreignBalance(USD_SAVINGS, NOV_3)).isEqualByComparingTo("1000.00");
    }

    @Test
    void sellingDollarsAboveTheBooksRateIsAGain() {
        BankTransaction dollarsOut = BankTransaction.imported(dollars, USD, NOV_3, new BigDecimal("-100.00"), "SELL USD", null, "u2");

        JournalEntry entry = review.transfer(chart, dollars, dollarsOut, bdo, new BigDecimal("5650.00"), FX, USD_AT_56)
                .entry().orElseThrow();

        assertThat(lineOn(entry, USD_SAVINGS).amount()).isEqualByComparingTo("5600.00");
        assertThat(lineOn(entry, CASH_IN_BANK).amount()).isEqualByComparingTo("5650.00");
        assertThat(lineOn(entry, FX).side()).isEqualTo(Side.CREDIT);
        assertThat(lineOn(entry, FX).amount()).isEqualByComparingTo("50.00");
        assertThat(entry.isBalanced()).isTrue();
    }

    @Test
    void sameCurrencyAmountsMustAgree() {
        BankTransaction out = BankTransaction.imported(bdo, PHP, NOV_3, new BigDecimal("-500"), "TO GCASH", null, "p2");

        assertThatThrownBy(() -> review.transfer(chart, bdo, out, gcash, new BigDecimal("499"), FX, USD_AT_56))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("same amount");
        JournalEntry entry = review.transfer(chart, bdo, out, gcash, new BigDecimal("500"), FX, USD_AT_56).entry().orElseThrow();
        assertThat(entry.lines()).hasSize(2);
    }

    @Test
    void theDifferenceNeedsAProperAccount() {
        BankTransaction pesosOut = BankTransaction.imported(bdo, PHP, NOV_3, new BigDecimal("-56500.00"), "BUY USD", null, "p3");

        assertThatThrownBy(() -> review.transfer(chart, bdo, pesosOut, dollars, new BigDecimal("1000.00"), CASH_IN_BANK, USD_AT_56))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("Exchange differences");
        assertThat(pesosOut.status()).isEqualTo(BankTransaction.Status.FOR_REVIEW);
    }

    private static JournalLine lineOn(JournalEntry entry, AccountId accountId) {
        return entry.lines().stream().filter(l -> l.accountId().equals(accountId)).findFirst().orElseThrow();
    }
}
