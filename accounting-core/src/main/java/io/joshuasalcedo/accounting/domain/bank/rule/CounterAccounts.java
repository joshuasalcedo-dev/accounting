package io.joshuasalcedo.accounting.domain.bank.rule;

import io.joshuasalcedo.accounting.domain.Side;
import io.joshuasalcedo.accounting.domain.bank.entity.BankAccount;
import io.joshuasalcedo.accounting.domain.bank.entity.BankTransaction;
import io.joshuasalcedo.accounting.domain.core.account.Account;
import io.joshuasalcedo.accounting.domain.core.account.AccountCategory;
import io.joshuasalcedo.accounting.domain.core.account.ChartOfAccounts;

import java.util.Comparator;
import java.util.List;
import java.util.Objects;

/**
 * The accounts that can take the other side of a bank transaction, most likely first, for a person,
 * a rule editor or an AI choosing where it goes.
 *
 * <p>Money out ({@link Side#DEBIT} on the other side) usually goes to an expense, cost of sales, an
 * asset bought, a debt paid off, or owner's drawings. Money in ({@link Side#CREDIT} on the other
 * side) usually comes from income, a loan or deposit received, owner's capital, or a customer
 * paying what they owe. Any account is still allowed, e.g. a refund credits an expense, so this
 * only orders the list; it never hides an account.
 */
public final class CounterAccounts {

    private static final List<AccountCategory> MONEY_OUT_ORDER = List.of(
            AccountCategory.EXPENSE, AccountCategory.ASSET, AccountCategory.LIABILITY,
            AccountCategory.EQUITY, AccountCategory.REVENUE);

    private static final List<AccountCategory> MONEY_IN_ORDER = List.of(
            AccountCategory.REVENUE, AccountCategory.ASSET, AccountCategory.LIABILITY,
            AccountCategory.EQUITY, AccountCategory.EXPENSE);

    private CounterAccounts() {
    }

    /** The account categories, most likely first, for the other side of an entry on {@code counterSide}. */
    public static List<AccountCategory> likelyCategories(Side counterSide) {
        Objects.requireNonNull(counterSide, "counterSide");
        return counterSide == Side.DEBIT ? MONEY_OUT_ORDER : MONEY_IN_ORDER;
    }

    /**
     * The active accounts in {@code chart} that can take the other side of {@code transaction},
     * most likely categories first, then by account id. The bank's own ledger account is left out.
     */
    public static List<Account> forTransaction(ChartOfAccounts chart, BankAccount bankAccount,
                                               BankTransaction transaction) {
        Objects.requireNonNull(chart, "chart");
        Objects.requireNonNull(bankAccount, "bankAccount");
        Objects.requireNonNull(transaction, "transaction");
        List<AccountCategory> order = likelyCategories(transaction.counterSide());
        return chart.accounts().stream()
                .filter(Account::isActive)
                .filter(a -> !a.id().equals(bankAccount.accountId()))
                .sorted(Comparator.<Account>comparingInt(a -> order.indexOf(a.category()))
                        .thenComparing(a -> a.id().value()))
                .toList();
    }
}
