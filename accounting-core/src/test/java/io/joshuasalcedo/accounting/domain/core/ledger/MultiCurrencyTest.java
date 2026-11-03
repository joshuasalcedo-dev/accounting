package io.joshuasalcedo.accounting.domain.core.ledger;

import io.joshuasalcedo.accounting.domain.core.account.DefaultChartOfAccounts;
import io.joshuasalcedo.accounting.domain.core.account.Account;
import io.joshuasalcedo.accounting.domain.core.account.AccountId;
import io.joshuasalcedo.accounting.domain.core.account.ChartOfAccounts;
import io.joshuasalcedo.accounting.domain.core.account.ChartOfAccountsEvent;
import io.joshuasalcedo.accounting.domain.core.account.DetailType;
import io.joshuasalcedo.accounting.domain.core.journal.JournalEntry;
import io.joshuasalcedo.accounting.domain.core.money.ExchangeRate;
import io.joshuasalcedo.accounting.domain.core.money.ExchangeRates;
import io.joshuasalcedo.accounting.domain.core.money.CryptoCoin;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static io.joshuasalcedo.accounting.domain.core.money.FiatCurrency.EUR;
import static io.joshuasalcedo.accounting.domain.core.money.FiatCurrency.PHP;
import static io.joshuasalcedo.accounting.domain.core.money.FiatCurrency.USD;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Books kept in PHP with some USD accounts. */
class MultiCurrencyTest {

    private static final LocalDate NOV_1 = LocalDate.of(2026, 11, 1);
    private static final LocalDate NOV_15 = LocalDate.of(2026, 11, 15);
    private static final LocalDate NOV_20 = LocalDate.of(2026, 11, 20);
    private static final LocalDate NOV_30 = LocalDate.of(2026, 11, 30);

    private static final AccountId PHP_BANK = new AccountId("10200");
    private static final AccountId USD_BANK = new AccountId("10300");
    private static final AccountId USD_RECEIVABLE = new AccountId("11100");
    private static final AccountId USD_PAYABLE = new AccountId("20100");
    private static final AccountId OWNERS_EQUITY = new AccountId("30000");
    private static final AccountId SALES = new AccountId("40000");
    private static final AccountId ADVERTISING = new AccountId("60000");
    private static final AccountId EXCHANGE_GAIN_OR_LOSS = new AccountId("90100");

    private ChartOfAccounts chart;
    private final List<JournalEntry> entries = new ArrayList<>();

    @BeforeEach
    void setUp() {
        chart = DefaultChartOfAccounts.create(PHP);
        chart.enableCurrency(USD);
        chart.add(Account.create(USD_BANK, DetailType.CashAndCashEquivalents.SAVINGS, "USD Savings", USD));
        chart.add(Account.create(USD_RECEIVABLE, DetailType.AccountsReceivable.ACCOUNTS_RECEIVABLE_A_R, "Receivables - USD", USD));
        chart.add(Account.create(USD_PAYABLE, DetailType.AccountsPayable.ACCOUNTS_PAYABLE_A_P, "Payables - USD", USD));
    }

    // ---- the chart

    @Test
    void theChartHasAFixedBaseCurrencyAndEnabledCurrencies() {
        assertThat(chart.baseCurrency()).isEqualTo(PHP);
        assertThat(chart.currencies()).containsExactly(PHP, USD);

        assertThatThrownBy(() -> chart.add(Account.create(new AccountId("10400"),
                DetailType.CashAndCashEquivalents.SAVINGS, "Euro Savings", EUR)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("not enabled");
        assertThatThrownBy(() -> chart.disableCurrency(PHP)).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> chart.disableCurrency(USD))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("still used");
    }

    @Test
    void enablingAndDisablingCurrenciesRecordsEvents() {
        chart.pullEvents();

        chart.enableCurrency(EUR);
        chart.enableCurrency(EUR); // already enabled: no second event
        chart.disableCurrency(EUR);

        assertThat(chart.pullEvents()).hasSize(2)
                .hasExactlyElementsOfTypes(ChartOfAccountsEvent.CurrencyEnabled.class,
                        ChartOfAccountsEvent.CurrencyDisabled.class);
    }

    // ---- journal lines

    @Test
    void foreignAccountsNeedTheForeignAmountAndARate() {
        JournalEntry entry = JournalEntry.create(chart, NOV_1, "Test");

        assertThatThrownBy(() -> entry.debit(account(USD_BANK), new BigDecimal("100")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("exchange rate");
        assertThatThrownBy(() -> entry.debit(account(USD_BANK), new BigDecimal("100"), ExchangeRate.of(PHP, USD, "0.018", NOV_1)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("rate from USD to PHP");
        assertThatThrownBy(() -> entry.debit(account(PHP_BANK), new BigDecimal("100"), usd("56", NOV_1)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("no exchange rate is needed");
        assertThatThrownBy(() -> entry.debit(account(USD_BANK), new BigDecimal("1.005"), usd("56", NOV_1)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void aForeignLineStoresTheRateAndTheBaseAmount() {
        JournalEntry entry = JournalEntry.create(chart, NOV_1, "Deposit")
                .debit(account(USD_BANK), new BigDecimal("100.00"), usd("56.2035", NOV_1))
                .credit(account(OWNERS_EQUITY), new BigDecimal("5620.35"));
        entry.post(chart);

        var line = entry.lines().getFirst();
        assertThat(line.amount()).isEqualByComparingTo("5620.35");
        assertThat(line.foreignAmount()).hasValueSatisfying(f -> {
            assertThat(f.currency()).isEqualTo(USD);
            assertThat(f.amount()).isEqualByComparingTo("100.00");
            assertThat(f.rate().rate()).isEqualByComparingTo("56.2035");
        });
    }

    // ---- charge in USD, get paid in USD, convert to PHP

    @Test
    void chargeInDollarsGetPaidInDollarsThenConvertToPesos() {
        // Nov 1: invoice a client $1,000 at 56.00 -> 56,000 PHP of sales
        post(JournalEntry.create(chart, NOV_1, "Invoice INV-0001")
                .debit(account(USD_RECEIVABLE), new BigDecimal("1000"), usd("56.00", NOV_1))
                .credit(account(SALES), new BigDecimal("56000")));

        // Nov 15: client pays $1,000 when the rate is 57.00. The receivable comes off at what it
        // was booked at (56.00); the extra 1,000 PHP is a realised exchange gain.
        ExchangeRate receivableRate = ledger().carryingRate(USD_RECEIVABLE, NOV_15).orElseThrow();
        assertThat(receivableRate.rate()).isEqualByComparingTo("56");
        post(JournalEntry.create(chart, NOV_15, "Payment for INV-0001")
                .debit(account(USD_BANK), new BigDecimal("1000"), usd("57.00", NOV_15))
                .credit(account(USD_RECEIVABLE), new BigDecimal("1000"), receivableRate)
                .credit(account(EXCHANGE_GAIN_OR_LOSS), new BigDecimal("1000")));

        // Nov 20: convert the $1,000 to pesos; the bank gives 56.50, so 56,500 PHP arrives. The
        // dollars come off at what they were booked at (57.00); the 500 PHP shortfall is a loss.
        ExchangeRate bankRate = ledger().carryingRate(USD_BANK, NOV_20).orElseThrow();
        assertThat(bankRate.rate()).isEqualByComparingTo("57");
        post(JournalEntry.create(chart, NOV_20, "Convert USD to PHP")
                .debit(account(PHP_BANK), new BigDecimal("56500"))
                .debit(account(EXCHANGE_GAIN_OR_LOSS), new BigDecimal("500"))
                .credit(account(USD_BANK), new BigDecimal("1000"), bankRate));

        Ledger ledger = ledger();
        assertThat(ledger.foreignBalance(USD_BANK, NOV_30)).isEqualByComparingTo("0");
        assertThat(ledger.balance(USD_BANK, NOV_30)).isEqualByComparingTo("0");
        assertThat(ledger.foreignBalance(USD_RECEIVABLE, NOV_30)).isEqualByComparingTo("0");
        assertThat(ledger.balance(PHP_BANK, NOV_30)).isEqualByComparingTo("56500");
        // Exchange gain or loss is an expense account: -500 means a net gain of 500
        assertThat(ledger.balance(EXCHANGE_GAIN_OR_LOSS, NOV_30)).isEqualByComparingTo("-500");

        assertThat(ledger.trialBalance(NOV_30).isBalanced()).isTrue();
        assertThat(ledger.incomeStatement(NOV_1, NOV_30).netIncome()).isEqualByComparingTo("56500");
        assertThat(ledger.balanceSheet(NOV_30).isBalanced()).isTrue();
        assertThat(ledger.balanceSheet(NOV_30).currency()).isEqualTo(PHP);
    }

    // ---- period-end revaluation

    @Test
    void revaluesForeignBalancesAtTheClosingRate() {
        post(JournalEntry.create(chart, NOV_1, "Owner deposits dollars")
                .debit(account(USD_BANK), new BigDecimal("1000"), usd("56", NOV_1))
                .credit(account(OWNERS_EQUITY), new BigDecimal("56000")));
        post(JournalEntry.create(chart, NOV_1, "Bill from a US supplier")
                .debit(account(ADVERTISING), new BigDecimal("28000"))
                .credit(account(USD_PAYABLE), new BigDecimal("500"), usd("56", NOV_1)));
        ExchangeRates closing = (from, to, date) -> Optional.of(ExchangeRate.of(from, to, "58", date));

        JournalEntry revaluation = ForeignExchangeRevaluation
                .draft(ledger(), NOV_30, closing, account(EXCHANGE_GAIN_OR_LOSS)).orElseThrow();
        post(revaluation);

        Ledger after = ledger();
        // the dollars are now worth 58,000 PHP (+2,000) and we owe 29,000 PHP (+1,000): net gain 1,000
        assertThat(after.balance(USD_BANK, NOV_30)).isEqualByComparingTo("58000");
        assertThat(after.foreignBalance(USD_BANK, NOV_30)).isEqualByComparingTo("1000");
        assertThat(after.balance(USD_PAYABLE, NOV_30)).isEqualByComparingTo("29000");
        assertThat(after.foreignBalance(USD_PAYABLE, NOV_30)).isEqualByComparingTo("500");
        assertThat(after.balance(EXCHANGE_GAIN_OR_LOSS, NOV_30)).isEqualByComparingTo("-1000");
        assertThat(after.trialBalance(NOV_30).isBalanced()).isTrue();

        // revaluing again at the same rate changes nothing
        assertThat(ForeignExchangeRevaluation.draft(after, NOV_30, closing, account(EXCHANGE_GAIN_OR_LOSS))).isEmpty();
    }

    @Test
    void revaluationNeedsARateForEveryForeignCurrency() {
        post(JournalEntry.create(chart, NOV_1, "Owner deposits dollars")
                .debit(account(USD_BANK), new BigDecimal("1000"), usd("56", NOV_1))
                .credit(account(OWNERS_EQUITY), new BigDecimal("56000")));

        assertThatThrownBy(() -> ForeignExchangeRevaluation.draft(ledger(), NOV_30,
                (from, to, date) -> Optional.empty(), account(EXCHANGE_GAIN_OR_LOSS)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("No exchange rate from USD to PHP");
    }

    @Test
    void theLedgerRefusesEntriesInAnotherBaseCurrency() {
        Account usdOnlyCash = Account.create(new AccountId("10100"), DetailType.CashAndCashEquivalents.CASH_ON_HAND, USD);
        Account usdOnlySales = Account.create(new AccountId("40000"), DetailType.Income.SALES_RETAIL, USD);
        ChartOfAccounts usdChart = ChartOfAccounts.create(USD);
        usdChart.add(usdOnlyCash);
        usdChart.add(usdOnlySales);
        JournalEntry usdBooks = JournalEntry.create(usdChart, NOV_1, "Wrong books")
                .debit(usdOnlyCash, BigDecimal.TEN).credit(usdOnlySales, BigDecimal.TEN);
        usdBooks.post(usdChart);

        assertThatThrownBy(() -> new Ledger(chart, List.of(usdBooks)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("another set of books");
    }

    // ---- crypto accounts

    @Test
    void aCryptoAccountHoldsCoinsWhileTheBooksStayInPesos() {
        AccountId btcWallet = new AccountId("18100");
        chart.enableCurrency(CryptoCoin.BTC);
        chart.add(Account.create(btcWallet, DetailType.NonCurrentAssets.DIGITAL_ASSETS, "BTC Wallet", CryptoCoin.BTC));

        post(JournalEntry.create(chart, NOV_1, "Buy 0.25 BTC")
                .debit(account(btcWallet), new BigDecimal("0.25"), ExchangeRate.of(CryptoCoin.BTC, PHP, "5800000", NOV_1))
                .credit(account(PHP_BANK), new BigDecimal("1450000")));

        Ledger ledger = ledger();
        assertThat(ledger.foreignBalance(btcWallet, NOV_30)).isEqualByComparingTo("0.25");
        assertThat(ledger.balance(btcWallet, NOV_30)).isEqualByComparingTo("1450000");
        assertThat(ledger.balanceSheet(NOV_30).currency()).isEqualTo(PHP);

        // crypto is not a monetary item, so the closing-rate revaluation leaves it at cost
        ExchangeRates closing = (from, to, date) -> Optional.of(ExchangeRate.of(from, to, "6000000", date));
        assertThat(ForeignExchangeRevaluation.draft(ledger, NOV_30, closing, account(EXCHANGE_GAIN_OR_LOSS))).isEmpty();
    }

    @Test
    void cryptoUnitsKeepTheirOwnDecimals() {
        AccountId ethWallet = new AccountId("18200");
        chart.enableCurrency(CryptoCoin.ETH);
        chart.add(Account.create(ethWallet, DetailType.NonCurrentAssets.DIGITAL_ASSETS, "ETH Wallet", CryptoCoin.ETH));

        JournalEntry entry = JournalEntry.create(chart, NOV_1, "Buy ETH")
                .debit(account(ethWallet), new BigDecimal("0.123456789012345678"), ExchangeRate.of(CryptoCoin.ETH, PHP, "200000", NOV_1));

        assertThat(entry.lines().getFirst().amount()).isEqualByComparingTo("24691.36");
    }

    // ---- helpers

    private void post(JournalEntry entry) {
        entry.post(chart);
        entries.add(entry);
    }

    private Ledger ledger() {
        return new Ledger(chart, entries);
    }

    private Account account(AccountId id) {
        return chart.find(id).orElseThrow();
    }

    private static ExchangeRate usd(String rate, LocalDate date) {
        return ExchangeRate.of(USD, PHP, rate, date);
    }
}
