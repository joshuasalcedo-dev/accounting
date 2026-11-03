package io.joshuasalcedo.accounting.domain.core.service;

import io.joshuasalcedo.accounting.domain.core.account.AccountId;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * Asks: what is this account's balance at the end of a day? The application answers it, e.g.
 * with {@code ledger::balance} (in the base currency) or {@code ledger::foreignBalance} (in the
 * account's own currency).
 */
@FunctionalInterface
public interface BalanceLookup {

    BigDecimal balance(AccountId accountId, LocalDate asOf);
}
