package io.joshuasalcedo.accounting.domain.core.report;

import io.joshuasalcedo.accounting.domain.core.money.FiatCurrency;
import io.joshuasalcedo.accounting.domain.core.account.AccountCategory;
import io.joshuasalcedo.accounting.domain.core.account.AccountType;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Profit and loss over a period:
 * income - cost of sales = gross profit;
 * gross profit - expenses = operating income;
 * operating income + other income - other expense = net income.
 *
 * @param from     the first day of the period
 * @param to       the last day of the period
 * @param currency the currency of every amount
 * @param balances the period's activity on revenue and expense accounts
 */
public record IncomeStatement(LocalDate from, LocalDate to, FiatCurrency currency, List<AccountBalance> balances)
        implements Report {

    public IncomeStatement {
        Objects.requireNonNull(from, "from");
        Objects.requireNonNull(to, "to");
        Objects.requireNonNull(currency, "currency");
        ReportChecks.requirePeriod(from, to);
        balances = List.copyOf(Objects.requireNonNull(balances, "balances"));
        ReportChecks.requireAccounts("Income Statement", balances.stream().map(AccountBalance::account).toList(),
                EnumSet.of(AccountCategory.REVENUE, AccountCategory.EXPENSE));
    }

    @Override
    public ReportType type() { return ReportType.INCOME_STATEMENT; }

    @Override
    public Optional<LocalDate> start() { return Optional.of(from); }

    @Override
    public LocalDate end() { return to; }

    public ReportSection income() { return section(AccountType.INCOME); }

    public ReportSection costOfSales() { return section(AccountType.COST_OF_SALES); }

    public ReportSection expenses() { return section(AccountType.EXPENSES); }

    public ReportSection otherIncome() { return section(AccountType.OTHER_INCOME); }

    public ReportSection otherExpense() { return section(AccountType.OTHER_EXPENSE); }

    public BigDecimal grossProfit() {
        return income().total().subtract(costOfSales().total());
    }

    public BigDecimal operatingIncome() {
        return grossProfit().subtract(expenses().total());
    }

    public BigDecimal netIncome() {
        return operatingIncome().add(otherIncome().total()).subtract(otherExpense().total());
    }

    /** Whether the period ended in a loss. */
    public boolean isLoss() {
        return netIncome().signum() < 0;
    }

    private ReportSection section(AccountType type) {
        return new ReportSection(type, balances.stream().filter(b -> b.account().type() == type).toList());
    }

    @Override
    public List<ReportLine> lines() {
        List<ReportLine> lines = new ArrayList<>();
        lines.addAll(income().lines(0));
        lines.addAll(costOfSales().lines(0));
        lines.add(ReportLine.total("Gross profit", grossProfit()));
        lines.addAll(expenses().lines(0));
        lines.add(ReportLine.total("Operating income", operatingIncome()));
        lines.addAll(otherIncome().lines(0));
        lines.addAll(otherExpense().lines(0));
        lines.add(ReportLine.total(isLoss() ? "Net loss" : "Net income", netIncome()));
        return lines;
    }
}
