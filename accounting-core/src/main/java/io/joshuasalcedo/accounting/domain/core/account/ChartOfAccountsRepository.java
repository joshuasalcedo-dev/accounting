package io.joshuasalcedo.accounting.domain.core.account;

import io.joshuasalcedo.accounting.domain.Repository;

/** Port for storing charts of accounts, each with all its accounts. */
public interface ChartOfAccountsRepository extends Repository<ChartOfAccounts, ChartOfAccountsId> {
}
