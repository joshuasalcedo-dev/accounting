package io.joshuasalcedo.accounting.domain.core.report;

import io.joshuasalcedo.accounting.domain.core.money.FiatCurrency;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Every account's balance on one date, split into debit and credit columns. The books are in
 * balance when the two columns are equal.
 *
 * @param asOf     the date of the report
 * @param currency the currency of every amount
 * @param balances the balances of every account
 */
public record TrialBalance(LocalDate asOf, FiatCurrency currency, List<AccountBalance> balances)
        implements Report {

    public TrialBalance {
        Objects.requireNonNull(asOf, "asOf");
        Objects.requireNonNull(currency, "currency");
        balances = Objects.requireNonNull(balances, "balances").stream()
                .sorted(Comparator.comparing(b -> b.account().id().value()))
                .toList();
        ReportChecks.requireAccounts("Trial Balance", balances.stream().map(AccountBalance::account).toList(),
                null);
    }

    @Override
    public ReportType type() { return ReportType.TRIAL_BALANCE; }

    @Override
    public Optional<LocalDate> start() { return Optional.empty(); }

    @Override
    public LocalDate end() { return asOf; }

    public BigDecimal totalDebits() {
        return balances.stream().map(AccountBalance::debit).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    public BigDecimal totalCredits() {
        return balances.stream().map(AccountBalance::credit).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    public boolean isBalanced() {
        return totalDebits().compareTo(totalCredits()) == 0;
    }

    /** Debits minus credits; zero when balanced. */
    public BigDecimal difference() {
        return totalDebits().subtract(totalCredits());
    }

    /** One line per account, showing its debit or credit; credits are shown as negative amounts. */
    @Override
    public List<ReportLine> lines() {
        List<ReportLine> lines = new ArrayList<>();
        for (AccountBalance b : balances) {
            BigDecimal shown = b.debit().signum() > 0 ? b.debit() : b.credit().negate();
            lines.add(ReportLine.account(b.account(), shown, 0));
        }
        lines.add(ReportLine.total("Total debits", totalDebits()));
        lines.add(ReportLine.total("Total credits", totalCredits()));
        return lines;
    }
}
