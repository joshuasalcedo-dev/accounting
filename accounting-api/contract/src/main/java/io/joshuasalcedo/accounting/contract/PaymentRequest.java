package io.joshuasalcedo.accounting.contract;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * Money that moved: a bill paid, an invoice's payment received, a commission paid out, a principal's share remitted.
 *
 * @param account the account it moved from or into, e.g. the bank account 10100
 */
public record PaymentRequest(@NotNull LocalDate date, @NotNull @Positive BigDecimal amount, @NotBlank String account) {
}
