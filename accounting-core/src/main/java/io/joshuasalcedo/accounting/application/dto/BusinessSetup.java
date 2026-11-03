package io.joshuasalcedo.accounting.application.dto;

import io.joshuasalcedo.accounting.domain.core.account.ChartOfAccountsId;
import io.joshuasalcedo.accounting.domain.core.money.Currency;
import io.joshuasalcedo.accounting.domain.core.money.FiatCurrency;

import java.util.Objects;
import java.util.Set;

/**
 * How a business's books are set up, usually from the application's configuration, e.g.
 * <pre>
 * accounting.business.chart-id=7c1e8a9e-...   # fixed, so every start finds the same books
 * accounting.business.currency=PHP
 * accounting.business.industry=commission-agency
 * accounting.business.currencies=USD
 * </pre>
 *
 * @param chartId      the books' id; the same on every start
 * @param baseCurrency the currency the books are kept in; can never change once they exist
 * @param industry     the starter chart to create them from, e.g. "commission-agency"
 * @param currencies   other currencies to enable, e.g. USD when payouts come in dollars
 */
public record BusinessSetup(ChartOfAccountsId chartId, FiatCurrency baseCurrency, String industry,
                            Set<Currency> currencies) {

    public BusinessSetup {
        Objects.requireNonNull(chartId, "chartId");
        Objects.requireNonNull(baseCurrency, "baseCurrency");
        Objects.requireNonNull(industry, "industry");
        currencies = Set.copyOf(currencies == null ? Set.of() : currencies);
    }
}
