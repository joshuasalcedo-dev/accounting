package io.joshuasalcedo.accounting.domain.core.account;


/**
 * Port: decides whether an account may be removed from a chart. The application supplies it,
 * typically by checking that no journal entry has a line on the account.
 */
@FunctionalInterface
public interface AccountValidator {

    boolean canDelete(ChartOfAccountsId chartId, AccountId accountId);
}
