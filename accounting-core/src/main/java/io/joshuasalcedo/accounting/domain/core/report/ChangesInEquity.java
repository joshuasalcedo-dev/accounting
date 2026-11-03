package io.joshuasalcedo.accounting.domain.core.report;

import io.joshuasalcedo.accounting.domain.core.money.FiatCurrency;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * How equity moved over a period:
 * closing = opening + net income + contributions - distributions + other changes.
 *
 * @param from           the first day of the period
 * @param to             the last day of the period
 * @param currency       the currency of every amount
 * @param openingEquity  total equity at the start of the period
 * @param netIncome      the period's net income (negative for a loss)
 * @param contributions  what owners put in during the period
 * @param distributions  what owners took out during the period (drawings, dividends)
 * @param otherChanges   anything else booked straight to equity, e.g. opening balances or a
 *                       prior-period correction; negative if it lowered equity
 */
public record ChangesInEquity(LocalDate from, LocalDate to, FiatCurrency currency, BigDecimal openingEquity,
                              BigDecimal netIncome, BigDecimal contributions, BigDecimal distributions,
                              BigDecimal otherChanges)
        implements Report {

    /** With no other changes. */
    public ChangesInEquity(LocalDate from, LocalDate to, FiatCurrency currency, BigDecimal openingEquity,
                           BigDecimal netIncome, BigDecimal contributions, BigDecimal distributions) {
        this(from, to, currency, openingEquity, netIncome, contributions, distributions, BigDecimal.ZERO);
    }

    public ChangesInEquity {
        Objects.requireNonNull(from, "from");
        Objects.requireNonNull(to, "to");
        Objects.requireNonNull(currency, "currency");
        Objects.requireNonNull(openingEquity, "openingEquity");
        Objects.requireNonNull(netIncome, "netIncome");
        Objects.requireNonNull(contributions, "contributions");
        Objects.requireNonNull(distributions, "distributions");
        Objects.requireNonNull(otherChanges, "otherChanges");
        ReportChecks.requirePeriod(from, to);
        if (contributions.signum() < 0 || distributions.signum() < 0) {
            throw new IllegalArgumentException("Contributions and distributions must not be negative");
        }
    }

    @Override
    public ReportType type() { return ReportType.CHANGES_IN_EQUITY; }

    @Override
    public Optional<LocalDate> start() { return Optional.of(from); }

    @Override
    public LocalDate end() { return to; }

    public BigDecimal closingEquity() {
        return openingEquity.add(netIncome).add(contributions).subtract(distributions).add(otherChanges);
    }

    @Override
    public List<ReportLine> lines() {
        List<ReportLine> lines = new java.util.ArrayList<>(List.of(
                ReportLine.subtotal("Equity at beginning of period", openingEquity, 0),
                ReportLine.subtotal(netIncome.signum() < 0 ? "Net loss" : "Net income", netIncome, 1),
                ReportLine.subtotal("Owner contributions", contributions, 1),
                ReportLine.subtotal("Owner distributions", distributions.negate(), 1)));
        if (otherChanges.signum() != 0) {
            lines.add(ReportLine.subtotal("Other changes in equity", otherChanges, 1));
        }
        lines.add(ReportLine.total("Equity at end of period", closingEquity()));
        return List.copyOf(lines);
    }
}
