package io.joshuasalcedo.accounting.domain.core.ledger;

import io.joshuasalcedo.accounting.domain.core.account.Account;
import io.joshuasalcedo.accounting.domain.core.account.AccountId;
import io.joshuasalcedo.accounting.domain.core.account.ChartOfAccounts;
import io.joshuasalcedo.accounting.domain.core.account.DetailType;
import io.joshuasalcedo.accounting.domain.core.journal.JournalEntry;
import io.joshuasalcedo.accounting.domain.core.money.ExchangeRate;
import io.joshuasalcedo.accounting.domain.core.money.ExchangeRates;
import io.joshuasalcedo.accounting.domain.core.money.FiatCurrency;
import io.joshuasalcedo.accounting.domain.core.report.IncomeStatement;
import io.joshuasalcedo.accounting.domain.core.service.ChartOfAccountsService;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static io.joshuasalcedo.accounting.domain.core.money.FiatCurrency.PHP;
import static io.joshuasalcedo.accounting.domain.core.money.FiatCurrency.USD;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Books kept in USD, their income statement shown in PHP. */
class TranslatedIncomeStatementTest {

    private static final LocalDate DAY_1 = LocalDate.of(2026, 1, 5);
    private static final LocalDate DAY_2 = LocalDate.of(2026, 1, 6);

    /** USD to PHP: 56 on day 1, 57 on day 2. */
    private static final Map<LocalDate, String> USD_PHP = Map.of(DAY_1, "56", DAY_2, "57");
    private static final ExchangeRates RATES = (from, to, date) -> from == USD && to == PHP && USD_PHP.containsKey(date)
            ? Optional.of(ExchangeRate.of(USD, PHP, USD_PHP.get(date), date))
            : Optional.empty();

    private final ChartOfAccounts chart = new ChartOfAccountsService().create(USD, List.of(
            account("10300", DetailType.CashAndCashEquivalents.E_WALLET, "GCash", PHP),
            account("11000", DetailType.AccountsReceivable.ACCOUNTS_RECEIVABLE_A_R, "Accounts receivable", USD),
            account("40100", DetailType.Income.COMMISSION_INCOME, "Commission", USD),
            account("60100", DetailType.Expenses.BANK_CHARGES, "Bank charges", PHP)));

    private final Ledger ledger = new Ledger(chart, List.of(
            post(JournalEntry.create(chart, DAY_1, "Invoice").debit(find("11000"), usd("100")).credit(find("40100"), usd("100"))),
            post(JournalEntry.create(chart, DAY_2, "Invoice").debit(find("11000"), usd("50")).credit(find("40100"), usd("50"))),
            // a PHP 560 bank charge, paid from GCash: 10.00 USD in the books
            post(JournalEntry.create(chart, DAY_2, "Bank charge")
                    .debit(find("60100"), php("560"), ExchangeRate.of(PHP, USD, "0.017857142857", DAY_2))
                    .credit(find("10300"), php("560"), ExchangeRate.of(PHP, USD, "0.017857142857", DAY_2)))));

    @Test
    void incomeIsTranslatedAtEachDaysRateAndPesoAccountsKeepTheirPesos() {
        IncomeStatement usd = ledger.balances().incomeStatement(DAY_1, DAY_2);
        IncomeStatement php = ledger.balances().incomeStatement(DAY_1, DAY_2, PHP, RATES);

        assertThat(usd.currency()).isEqualTo(USD);
        assertThat(usd.netIncome()).isEqualByComparingTo("140.00");
        assertThat(php.currency()).isEqualTo(PHP);
        assertThat(php.income().total()).isEqualByComparingTo("8450.00");   // 100 x 56 + 50 x 57
        assertThat(php.expenses().total()).isEqualByComparingTo("560");     // its own pesos, not 10.00 x 57
        assertThat(php.netIncome()).isEqualByComparingTo("7890.00");
    }

    @Test
    void theBaseCurrencyNeedsNoRates() {
        IncomeStatement usd = ledger.balances().incomeStatement(DAY_1, DAY_2, USD, (from, to, date) -> Optional.empty());

        assertThat(usd.netIncome()).isEqualByComparingTo("140.00");
    }

    @Test
    void aMissingRateNamesTheDay() {
        ExchangeRates onlyDay1 = (from, to, date) -> date.equals(DAY_1) ? RATES.find(from, to, date) : Optional.empty();

        assertThatThrownBy(() -> ledger.balances().incomeStatement(DAY_1, DAY_2, PHP, onlyDay1))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("USD to PHP for 2026-01-06");
    }

    private static Account account(String code, DetailType detail, String name, FiatCurrency currency) {
        return Account.create(new AccountId(code), detail, name, currency);
    }

    private Account find(String code) {
        return chart.find(new AccountId(code)).orElseThrow();
    }

    private JournalEntry post(JournalEntry entry) {
        entry.post(chart);
        return entry;
    }

    private static BigDecimal usd(String amount) {
        return new BigDecimal(amount);
    }

    private static BigDecimal php(String amount) {
        return new BigDecimal(amount);
    }
}
