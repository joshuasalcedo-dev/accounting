package io.joshuasalcedo.accounting.application.repository;

import io.joshuasalcedo.accounting.domain.contact.principal.Principal;
import io.joshuasalcedo.accounting.domain.contact.principal.PrincipalId;
import io.joshuasalcedo.accounting.domain.core.account.ChartOfAccountsId;

import java.util.List;

/** Port for storing principals. */
public interface PrincipalRepository extends Repository<Principal, PrincipalId> {
    /** Every principal in one set of books, by name. */
    List<Principal> findByChart(ChartOfAccountsId chartId);
}
