package io.joshuasalcedo.accounting.application.template;

import io.joshuasalcedo.accounting.application.dto.Industry;
import io.joshuasalcedo.accounting.domain.core.account.Account;
import io.joshuasalcedo.accounting.domain.core.account.AccountId;
import io.joshuasalcedo.accounting.domain.core.money.Currency;

import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * The starter accounts for one industry. Every business gets its own chart of accounts; when one
 * is set up, its chart is created from its industry's template, every account in the business's
 * base currency. The business then renames, adds or deactivates accounts in its own chart; the
 * template does not change.
 *
 * <p>Templates are metadata, kept in {@code templates/accounts} in resources (one folder per
 * industry) and read by {@link ResourceChartTemplates}.
 *
 * @param industry the industry it is for
 * @param accounts its accounts; codes are unique
 */
public record ChartTemplate(Industry industry, List<AccountTemplate> accounts) {

    public ChartTemplate {
        Objects.requireNonNull(industry, "industry");
        accounts = List.copyOf(Objects.requireNonNull(accounts, "accounts"));
        if (accounts.isEmpty()) {
            throw new IllegalArgumentException("The " + industry.name() + " template has no accounts");
        }
        Set<AccountId> seen = new HashSet<>();
        for (AccountTemplate account : accounts) {
            if (!seen.add(account.id())) {
                throw new IllegalArgumentException("The " + industry.name() + " template has account "
                        + account.id() + " twice");
            }
        }
    }

    /**
     * New, active accounts made from the template: each in its own currency when it names one, the rest in
     * {@code baseCurrency}. The chart enables every currency they use when it is created.
     */
    public List<Account> toAccounts(Currency baseCurrency) {
        Objects.requireNonNull(baseCurrency, "baseCurrency");
        return accounts.stream().map(a -> a.toAccount(baseCurrency)).toList();
    }
}
