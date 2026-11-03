package io.joshuasalcedo.accounting.domain.core.money;

import java.time.LocalDate;
import java.util.Optional;

/**
 * Port: where exchange rates come from (a central bank feed, a rates API, rates typed in by an
 * accountant). The application supplies it.
 *
 * <p>Rates are used to suggest the rate when recording a foreign-currency entry and to revalue
 * foreign balances at period end. The rate actually used is stored on the journal line, so the
 * books never change when this source changes.
 */
public interface ExchangeRates {

    /** The rate from {@code from} to {@code to} for {@code date}, if known. */
    Optional<ExchangeRate> find(Currency from, Currency to, LocalDate date);

    /**
     * Like {@link #find}, but required.
     *
     * @throws IllegalStateException if no rate is known
     */
    default ExchangeRate require(Currency from, Currency to, LocalDate date) {
        return find(from, to, date).orElseThrow(() -> new IllegalStateException(
                "No exchange rate from " + from.code() + " to " + to.code() + " for " + date));
    }
}
