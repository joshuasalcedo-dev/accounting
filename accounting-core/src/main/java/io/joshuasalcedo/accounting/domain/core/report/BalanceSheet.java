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
 * What the business owns and owes on one date. It balances when
 * assets = liabilities + equity + current-period earnings.
 *
 * @param asOf             the date of the report
 * @param currency         the currency of every amount
 * @param balances         the balances of asset, liability and equity accounts
 * @param currentEarnings  net income not yet closed into equity (from the income statement)
 */
public record BalanceSheet(LocalDate asOf, FiatCurrency currency, List<AccountBalance> balances,
                           BigDecimal currentEarnings) implements Report {

    public BalanceSheet {
        Objects.requireNonNull(asOf, "asOf");
        Objects.requireNonNull(currency, "currency");
        Objects.requireNonNull(currentEarnings, "currentEarnings");
        balances = List.copyOf(Objects.requireNonNull(balances, "balances"));
        ReportChecks.requireAccounts("Balance Sheet", balances.stream().map(AccountBalance::account).toList(),
                EnumSet.of(AccountCategory.ASSET, AccountCategory.LIABILITY, AccountCategory.EQUITY));
    }

    @Override
    public ReportType type() { return ReportType.BALANCE_SHEET; }

    @Override
    public Optional<LocalDate> start() { return Optional.empty(); }

    @Override
    public LocalDate end() { return asOf; }

    public List<ReportSection> assets() { return sections(AccountCategory.ASSET); }

    public List<ReportSection> liabilities() { return sections(AccountCategory.LIABILITY); }

    public List<ReportSection> equity() { return sections(AccountCategory.EQUITY); }

    public BigDecimal totalAssets() { return ReportSection.total(assets()); }

    public BigDecimal totalLiabilities() { return ReportSection.total(liabilities()); }

    /** Equity accounts plus current-period earnings. */
    public BigDecimal totalEquity() { return ReportSection.total(equity()).add(currentEarnings); }

    public BigDecimal totalLiabilitiesAndEquity() { return totalLiabilities().add(totalEquity()); }

    /** Whether assets equal liabilities plus equity. */
    public boolean isBalanced() {
        return totalAssets().compareTo(totalLiabilitiesAndEquity()) == 0;
    }

    /** Assets minus liabilities and equity; zero when balanced. */
    public BigDecimal difference() {
        return totalAssets().subtract(totalLiabilitiesAndEquity());
    }

    private List<ReportSection> sections(AccountCategory category) {
        return ReportSection.byType(balances, AccountType.of(category));
    }

    @Override
    public List<ReportLine> lines() {
        List<ReportLine> lines = new ArrayList<>();
        lines.add(ReportLine.header("Assets", 0));
        assets().forEach(s -> lines.addAll(s.lines(1)));
        lines.add(ReportLine.total("Total assets", totalAssets()));
        lines.add(ReportLine.header("Liabilities", 0));
        liabilities().forEach(s -> lines.addAll(s.lines(1)));
        lines.add(ReportLine.subtotal("Total liabilities", totalLiabilities(), 0));
        lines.add(ReportLine.header("Equity", 0));
        equity().forEach(s -> lines.addAll(s.lines(1)));
        lines.add(ReportLine.subtotal("Current period earnings", currentEarnings, 1));
        lines.add(ReportLine.subtotal("Total equity", totalEquity(), 0));
        lines.add(ReportLine.total("Total liabilities and equity", totalLiabilitiesAndEquity()));
        return lines;
    }
}
