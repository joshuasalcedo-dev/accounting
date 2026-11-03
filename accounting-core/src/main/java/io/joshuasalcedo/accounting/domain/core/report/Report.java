package io.joshuasalcedo.accounting.domain.core.report;

import io.joshuasalcedo.accounting.domain.core.money.FiatCurrency;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

/**
 * A report. Each standard report is a concrete implementation ({@link BalanceSheet},
 * {@link IncomeStatement}, {@link TrialBalance}, {@link CashFlowStatement},
 * {@link ChangesInEquity}, {@link GeneralLedger}) whose fields are exactly what it needs, and
 * which does its own calculations. Extensions can implement it for their own reports, with
 * {@link ReportType#CUSTOM}.
 */
public interface Report {

    ReportType type();

    FiatCurrency currency();

    /** The first day of the period; empty for a report on a single date. */
    Optional<LocalDate> start();

    /** The last day of the period, or the single date of the report. */
    LocalDate end();

    /** The report as display lines, in order. */
    List<ReportLine> lines();

    /** The heading; the report type's name unless an implementation says otherwise. */
    default String title() {
        return type().displayName();
    }

    /** Whether the report is for a single date rather than a period. */
    default boolean isAsOfDate() {
        return start().isEmpty();
    }

    /** The dates as text, e.g. "As of 2026-12-31" or "2026-01-01 to 2026-12-31". */
    default String periodText() {
        return start().map(s -> s + " to " + end()).orElse("As of " + end());
    }

    /** The amount of the first subtotal or total line with this label. */
    default Optional<BigDecimal> amountOf(String label) {
        return lines().stream()
                .filter(l -> l.kind() == ReportLine.Kind.SUBTOTAL || l.kind() == ReportLine.Kind.TOTAL)
                .filter(l -> l.label().equals(label))
                .map(ReportLine::amount)
                .findFirst();
    }
}
