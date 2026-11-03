package io.joshuasalcedo.accounting.domain.core.service;

import io.joshuasalcedo.accounting.domain.core.account.Account;
import io.joshuasalcedo.accounting.domain.core.account.AccountId;
import io.joshuasalcedo.accounting.domain.core.account.AccountValidator;
import io.joshuasalcedo.accounting.domain.core.account.ChartOfAccounts;
import io.joshuasalcedo.accounting.domain.core.account.ChartOfAccountsId;
import io.joshuasalcedo.accounting.domain.core.money.FiatCurrency;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;

/**
 * Changes to a chart that need more than the chart itself knows, such as an account's balance.
 * Works only on the objects and lookups it is given; the caller loads, saves and publishes.
 */
public final class ChartOfAccountsService {

    /**
     * Creates a business's own chart of accounts holding {@code accounts}, e.g. made from a starter
     * template or copied from another business's chart. Accounts
     * in other currencies get their currency enabled; child accounts are added under their parents,
     * which must be in the list.
     *
     * @throws IllegalArgumentException if two accounts share a code, or a parent is missing or does
     *                                  not fit its child
     */
    public ChartOfAccounts create(FiatCurrency baseCurrency, List<Account> accounts) {
        return create(ChartOfAccountsId.newId(), baseCurrency, accounts);
    }

    /** As {@link #create(FiatCurrency, List)}, with a known id for the books. */
    public ChartOfAccounts create(ChartOfAccountsId id, FiatCurrency baseCurrency, List<Account> accounts) {
        Objects.requireNonNull(baseCurrency, "baseCurrency");
        Objects.requireNonNull(accounts, "accounts");
        ChartOfAccounts chart = ChartOfAccounts.create(id, baseCurrency);
        accounts.stream().map(Account::currency).distinct()
                .filter(currency -> !currency.equals(baseCurrency))
                .forEach(chart::enableCurrency);
        List<Account> waiting = new java.util.ArrayList<>(accounts);
        while (!waiting.isEmpty()) {
            List<Account> ready = waiting.stream()
                    .filter(a -> a.parentId().map(p -> chart.find(p).isPresent()).orElse(true))
                    .toList();
            if (ready.isEmpty()) {
                throw new IllegalArgumentException("Parent account " + waiting.getFirst().parentId().orElseThrow()
                        + " of " + waiting.getFirst() + " is not in the list");
            }
            for (Account account : ready) {
                if (account.parentId().isPresent()) {
                    chart.addUnder(account.parentId().get(), account);
                } else {
                    chart.add(account);
                }
            }
            waiting.removeAll(ready);
        }
        return chart;
    }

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
