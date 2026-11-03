package io.joshuasalcedo.accounting.domain;

import io.joshuasalcedo.accounting.application.dto.Industry;
import io.joshuasalcedo.accounting.application.template.ChartTemplate;
import io.joshuasalcedo.accounting.application.template.ResourceChartTemplates;
import io.joshuasalcedo.accounting.domain.core.account.ChartOfAccounts;
import io.joshuasalcedo.accounting.domain.core.money.FiatCurrency;
import io.joshuasalcedo.accounting.domain.core.service.ChartOfAccountsService;

/** Charts for tests, made from the built-in templates the way a business's chart is made. */
public final class TestCharts {

    private static final ChartTemplate GENERAL =
            new ResourceChartTemplates().findByIndustry(Industry.GENERAL).orElseThrow();

    private TestCharts() {
    }

    /** A new chart with the general business accounts, all in {@code currency}. */
    public static ChartOfAccounts general(FiatCurrency currency) {
        return new ChartOfAccountsService().create(currency, GENERAL.toAccounts(currency));
    }
}
