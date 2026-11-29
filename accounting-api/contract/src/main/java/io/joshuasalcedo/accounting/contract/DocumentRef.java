package io.joshuasalcedo.accounting.contract;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/**
 * A vendor's bill or a customer's invoice as its contact keeps track of it.
 *
 * @param balance what is still owed on it; zero until it is posted, once paid, or when voided
 */
public record DocumentRef(UUID id, String number, LocalDate date, LocalDate dueDate, BigDecimal total, BigDecimal balance,
                          DocumentStatus status) {
}
