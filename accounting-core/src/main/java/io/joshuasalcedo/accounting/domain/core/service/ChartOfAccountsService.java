package io.joshuasalcedo.accounting.domain.core.service;

import io.joshuasalcedo.accounting.domain.core.account.Account;
import io.joshuasalcedo.accounting.domain.core.account.AccountId;
import io.joshuasalcedo.accounting.domain.core.account.AccountValidator;
import io.joshuasalcedo.accounting.domain.core.account.ChartOfAccounts;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Objects;

/**
 * Changes to a chart that need more than the chart itself knows, such as an account's balance.
 * Works only on the objects and lookups it is given; the caller loads, saves and publishes.
 */
public final class ChartOfAccountsService {

    /**
     * Deactivates an account, but only if it holds nothing at the end of {@code asOf}: no balance in
     * the base currency and none in its own currency. A deactivated account with money in it would
     * quietly hide that money from new postings.
     *
     * @param baseBalance the balance in the base currency, e.g. {@code ledger::balance}
     * @param ownBalance  the balance in the account's own currency, e.g. {@code ledger::foreignBalance}
     * @throws IllegalStateException if the account still holds a balance, or has active children
     */
    public void deactivate(ChartOfAccounts chart, AccountId accountId, LocalDate asOf,
                           BalanceLookup baseBalance, BalanceLookup ownBalance) {
        Objects.requireNonNull(chart, "chart");
        Objects.requireNonNull(asOf, "asOf");
        Objects.requireNonNull(baseBalance, "baseBalance");
        Objects.requireNonNull(ownBalance, "ownBalance");
        Account account = chart.find(Objects.requireNonNull(accountId, "accountId"))
                .orElseThrow(() -> new IllegalArgumentException("Account " + accountId + " is not in the chart"));
        if (!account.isActive()) return;

        BigDecimal base = baseBalance.balance(accountId, asOf);
        BigDecimal own = ownBalance.balance(accountId, asOf);
        if (base.signum() != 0 || own.signum() != 0) {
            String shown = account.currency().equals(chart.baseCurrency())
                    ? base.toPlainString() + " " + chart.baseCurrency().code()
                    : own.toPlainString() + " " + account.currency().code() + " (" + base.toPlainString() + " "
                      + chart.baseCurrency().code() + ")";
            throw new IllegalStateException("Account " + account + " still holds " + shown + " on " + asOf
                    + "; move it to another account before deactivating");
        }
        chart.deactivate(accountId);
    }

    /**
     * Removes an account, but only if {@code validator} allows it, e.g. it was never posted to.
     * Same as {@link ChartOfAccounts#remove}; here so every chart change has one place to go.
     */
    public void remove(ChartOfAccounts chart, AccountId accountId, AccountValidator validator) {
        Objects.requireNonNull(chart, "chart").remove(accountId, validator);
    }
}
