package io.joshuasalcedo.accounting.domain.core.money;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.Objects;

/**
 * How many units of {@code to} one unit of {@code from} was worth on {@code date}, e.g.
 * 1 USD = 56.20 PHP or 1 BTC = 5,800,000 PHP on 2026-11-03.
 *
 * @param from the currency being converted
 * @param to   the currency it is converted into
 * @param rate units of {@code to} per one unit of {@code from}; positive
 * @param date the day the rate applies to
 */
public record ExchangeRate(Currency from, Currency to, BigDecimal rate, LocalDate date) {

    public ExchangeRate {
        Objects.requireNonNull(from, "from");
        Objects.requireNonNull(to, "to");
        Objects.requireNonNull(rate, "rate");
        Objects.requireNonNull(date, "date");
        if (from.equals(to)) {
            throw new IllegalArgumentException("An exchange rate needs two different currencies, got " + from.code());
        }
        if (from.isUnknown() || to.isUnknown()) {
            throw new IllegalArgumentException("An exchange rate needs real currencies");
        }
        if (rate.signum() <= 0) {
            throw new IllegalArgumentException("Exchange rate must be positive: " + rate);
        }
    }

    public static ExchangeRate of(Currency from, Currency to, String rate, LocalDate date) {
        return new ExchangeRate(from, to, new BigDecimal(rate), date);
    }

    /**
     * Converts an amount in {@code from} into {@code to}, rounded half-even to {@code to}'s decimal
     * places, e.g. 100.00 USD at 56.2035 = 5620.35 PHP.
     */
    public BigDecimal convert(BigDecimal amount) {
        Objects.requireNonNull(amount, "amount");
        return amount.multiply(rate).setScale(to.decimalPlaces(), RoundingMode.HALF_EVEN);
    }

    @Override
    public String toString() {
        return "1 " + from.code() + " = " + rate.toPlainString() + " " + to.code() + " on " + date;
    }
}
