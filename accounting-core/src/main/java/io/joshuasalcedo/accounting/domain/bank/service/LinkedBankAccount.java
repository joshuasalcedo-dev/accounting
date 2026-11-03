package io.joshuasalcedo.accounting.domain.bank.service;

import io.joshuasalcedo.accounting.domain.bank.entity.BankAccount;
import io.joshuasalcedo.accounting.domain.core.account.AccountId;
import io.joshuasalcedo.accounting.domain.core.account.ChartOfAccountsId;

import java.util.Optional;

/**
 * Asks: is a bank account already linked to this ledger account? The application answers it,
 * e.g. with {@code bankAccountRepository::findByAccount}.
 */
@FunctionalInterface
public interface LinkedBankAccount {

    Optional<BankAccount> findByAccount(ChartOfAccountsId chartId, AccountId accountId);

    /** For when there are no bank accounts yet. */
    static LinkedBankAccount none() {
        return (chartId, accountId) -> Optional.empty();
    }
}
