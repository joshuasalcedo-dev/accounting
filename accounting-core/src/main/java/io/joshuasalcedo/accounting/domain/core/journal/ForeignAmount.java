package io.joshuasalcedo.accounting.domain.core.journal;

import io.joshuasalcedo.accounting.domain.core.money.Currency;
import io.joshuasalcedo.accounting.domain.core.money.ExchangeRate;

import java.math.BigDecimal;
import java.util.Objects;
import java.util.Optional;

/**
 * The part of a journal line in the account's own currency, when that is not the base currency:
 * e.g. 100.00 USD at 56.20 for a line of 5,620.00 PHP.
 *
 * <p>A revaluation line has an amount of zero and no rate: it only moves the base amount, to bring
 * a foreign balance to the closing rate.
 *
 * @param currency the account's currency
 * @param amount   the amount in that currency; zero only for a revaluation
 * @param rate     the rate used to get the base amount; null only for a revaluation
 */
public record ForeignAmount(Currency currency, BigDecimal amount, ExchangeRate rate) {

    public ForeignAmount {
        Objects.requireNonNull(currency, "currency");
        Objects.requireNonNull(amount, "amount");
        if (amount.signum() < 0) {
            throw new IllegalArgumentException("Foreign amount must not be negative: " + amount);
        }
        if (amount.signum() > 0 && rate == null) {
            throw new IllegalArgumentException("A foreign amount needs the exchange rate it was converted at");
        }
        if (rate != null && !rate.from().equals(currency)) {
            throw new IllegalArgumentException("Rate " + rate + " is not from " + currency.code());
        }
    }

    /** A line that only revalues the base amount, keeping the foreign amount unchanged. */
    static ForeignAmount revaluation(Currency currency) {
        return new ForeignAmount(currency, BigDecimal.ZERO, null);
    }

    public boolean isRevaluation() {
        return amount.signum() == 0;
    }

    public Optional<ExchangeRate> exchangeRate() {
        return Optional.ofNullable(rate);
    }
}
