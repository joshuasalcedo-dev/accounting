package io.joshuasalcedo.accounting.application.dto;

import io.joshuasalcedo.accounting.domain.core.Tag;
import io.joshuasalcedo.accounting.domain.core.account.AccountId;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.YearMonth;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Straight-line depreciation of one asset: {@code cost - salvage} spread evenly over {@code months}
 * months from {@code firstMonth}, each month on the last day: Dr {@code expense} / Cr
 * {@code accumulated}. The last month takes the cents left by rounding, so the total is exact.
 * The application keeps its schedules; {@code AccountingService.depreciate} books a month, and
 * booking the same month twice books it once.
 *
 * @param asset       a short name for the asset, unique in the books, e.g. "laptop-2026-01"
 * @param expense     the depreciation expense account, e.g. 90000
 * @param accumulated the accumulated depreciation account, e.g. 15900
 * @param scale       decimals of the books' currency, e.g. 2
 */
public record DepreciationSchedule(String asset, AccountId expense, AccountId accumulated, BigDecimal cost,
                                   BigDecimal salvage, YearMonth firstMonth, int months, int scale, List<Tag> tags) {

    public DepreciationSchedule {
        Objects.requireNonNull(asset, "asset");
        Objects.requireNonNull(expense, "expense");
        Objects.requireNonNull(accumulated, "accumulated");
        Objects.requireNonNull(cost, "cost");
        Objects.requireNonNull(firstMonth, "firstMonth");
        salvage = salvage == null ? BigDecimal.ZERO : salvage;
        tags = List.copyOf(tags == null ? List.of() : tags);
        if (asset.isBlank()) {
            throw new IllegalArgumentException("Name the asset");
        }
        if (months <= 0) {
            throw new IllegalArgumentException("Depreciate over at least one month");
        }
        if (cost.signum() <= 0 || salvage.signum() < 0 || salvage.compareTo(cost) >= 0) {
            throw new IllegalArgumentException("Cost must be positive and above the salvage value");
        }
    }

    /** Over {@code months} months, to a zero salvage value, in a currency with 2 decimals. */
    public static DepreciationSchedule straightLine(String asset, AccountId expense, AccountId accumulated,
                                                    BigDecimal cost, YearMonth firstMonth, int months) {
        return new DepreciationSchedule(asset, expense, accumulated, cost, BigDecimal.ZERO, firstMonth, months, 2, List.of());
    }

    /** The amount for {@code month}: nothing before the first month or after the last. */
    public BigDecimal amountFor(YearMonth month) {
        if (month.isBefore(firstMonth) || !month.isBefore(firstMonth.plusMonths(months))) {
            return BigDecimal.ZERO.setScale(scale);
        }
        BigDecimal total = cost.subtract(salvage);
        BigDecimal monthly = total.divide(BigDecimal.valueOf(months), scale, RoundingMode.HALF_EVEN);
        boolean last = month.equals(firstMonth.plusMonths(months - 1L));
        return last ? total.subtract(monthly.multiply(BigDecimal.valueOf(months - 1L))) : monthly;
    }

    /** The month's entry, or empty when the month is outside the schedule. */
    public Optional<TransactionRecord> recordFor(YearMonth month) {
        BigDecimal amount = amountFor(month);
        if (amount.signum() == 0) {
            return Optional.empty();
        }
        return Optional.of(new TransactionRecord("depreciation-" + asset + "-" + month, month.atEndOfMonth(),
                "Depreciation of " + asset + ", " + month, null,
                List.of(TransactionRecord.Line.debit(expense, amount), TransactionRecord.Line.credit(accumulated, amount)),
                tags));
    }
}
