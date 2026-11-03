package io.joshuasalcedo.accounting.application.repository;

import io.joshuasalcedo.accounting.domain.core.account.ChartOfAccountsId;
import io.joshuasalcedo.accounting.domain.core.account.ChartOfAccounts;


/** Port for storing charts of accounts, each with all its accounts. */
public interface ChartOfAccountsRepository extends Repository<ChartOfAccounts, ChartOfAccountsId> {
}
