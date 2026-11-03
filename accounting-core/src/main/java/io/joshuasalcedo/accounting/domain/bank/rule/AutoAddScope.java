package io.joshuasalcedo.accounting.domain.bank.rule;

import io.joshuasalcedo.accounting.domain.Side;
import io.joshuasalcedo.accounting.domain.bank.entity.BankTransaction;
import io.joshuasalcedo.accounting.domain.core.account.Account;
import io.joshuasalcedo.accounting.domain.core.account.AccountCategory;
import io.joshuasalcedo.accounting.domain.core.account.AccountId;
import io.joshuasalcedo.accounting.domain.core.account.ChartOfAccounts;

import java.util.Objects;
import java.util.Set;

/**
 * Which accounts a suggestion may book to <i>without a person</i>, on each side. Even a correct
 * suggestion to an account outside the scope waits for review. By default, money out may only be
 * added automatically to expenses, money in only to revenue, and nothing is excluded automatically:
 * anything touching the balance sheet (loans, equity, other assets) is for a person to confirm.
 *
 * @param whenMoneyOut  the categories allowed when the bank is credited (the other side is a debit)
 * @param whenMoneyIn   the categories allowed when the bank is debited (the other side is a credit)
 * @param allowExclude  whether a suggestion to exclude may be accepted automatically
 */
public record AutoAddScope(Set<AccountCategory> whenMoneyOut, Set<AccountCategory> whenMoneyIn, boolean allowExclude) {

    public static final AutoAddScope DEFAULT =
            new AutoAddScope(Set.of(AccountCategory.EXPENSE), Set.of(AccountCategory.REVENUE), false);

    public AutoAddScope {
        whenMoneyOut = Set.copyOf(Objects.requireNonNull(whenMoneyOut, "whenMoneyOut"));
        whenMoneyIn = Set.copyOf(Objects.requireNonNull(whenMoneyIn, "whenMoneyIn"));
    }

    /** Whether {@code suggestion} for {@code transaction} stays inside the scope. */
    public boolean allows(ChartOfAccounts chart, BankTransaction transaction, Suggestion suggestion) {
        Objects.requireNonNull(chart, "chart");
        Objects.requireNonNull(transaction, "transaction");
        Objects.requireNonNull(suggestion, "suggestion");
        if (suggestion.kind() == Suggestion.Kind.EXCLUDE) {
            return allowExclude;
        }
        Set<AccountCategory> allowed = transaction.side() == Side.CREDIT ? whenMoneyOut : whenMoneyIn;
        for (AccountId accountId : suggestion.template().accounts()) {
            Account account = chart.find(accountId).orElse(null);
            if (account == null || !allowed.contains(account.category())) {
                return false;
            }
        }
        return true;
    }
}
