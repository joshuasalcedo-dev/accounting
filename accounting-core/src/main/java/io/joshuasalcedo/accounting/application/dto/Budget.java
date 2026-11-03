package io.joshuasalcedo.accounting.application.dto;

import io.joshuasalcedo.accounting.domain.core.account.AccountId;

import java.math.BigDecimal;
import java.util.Map;
import java.util.Objects;

/**
 * Planned amounts for a period, per account, on each account's normal side (income and expenses
 * as positive amounts). The application keeps its budgets; {@code ReportingService.budgetComparison}
 * sets them against what happened.
 *
 * @param name e.g. "2026 plan"
 */
public record Budget(String name, Map<AccountId, BigDecimal> amounts) {

    public Budget {
        Objects.requireNonNull(name, "name");
        amounts = Map.copyOf(Objects.requireNonNull(amounts, "amounts"));
    }

    /** One account's planned and actual amounts. {@code variance} is actual minus budget. */
    public record Line(AccountId accountId, String accountName, BigDecimal budget, BigDecimal actual, BigDecimal variance) {
    }
}
