package io.joshuasalcedo.accounting.contract;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.time.LocalDate;

/** Voiding a bill or an invoice: on what day, and why. What it booked is reversed on that day. */
public record VoidRequest(@NotNull LocalDate date, @NotBlank String reason) {
}
