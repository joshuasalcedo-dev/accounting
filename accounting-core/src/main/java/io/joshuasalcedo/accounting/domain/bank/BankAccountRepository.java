package io.joshuasalcedo.accounting.domain.bank;

import io.joshuasalcedo.accounting.domain.Repository;
import io.joshuasalcedo.accounting.domain.bank.entity.BankAccount;
import io.joshuasalcedo.accounting.domain.bank.entity.BankAccountId;
import io.joshuasalcedo.accounting.domain.core.account.AccountId;
import io.joshuasalcedo.accounting.domain.core.account.ChartOfAccountsId;

import java.util.List;
import java.util.Optional;

/**
 * Port for storing bank accounts. Implementations must keep one bank account per ledger account:
 * {@link #findByAccount} returns at most one.
 */
public interface BankAccountRepository extends Repository<BankAccount, BankAccountId> {

    /** The bank account linked to ledger account {@code accountId} in {@code chartId}, if any. */
    Optional<BankAccount> findByAccount(ChartOfAccountsId chartId, AccountId accountId);

    /** Every bank account in one chart of accounts. */
    List<BankAccount> findByChart(ChartOfAccountsId chartId);
}
