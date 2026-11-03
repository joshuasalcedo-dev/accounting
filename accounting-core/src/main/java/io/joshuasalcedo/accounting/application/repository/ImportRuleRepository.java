package io.joshuasalcedo.accounting.application.repository;

import io.joshuasalcedo.accounting.domain.bank.rule.ImportRule;
import io.joshuasalcedo.accounting.domain.bank.rule.ImportRuleId;
import io.joshuasalcedo.accounting.domain.core.account.ChartOfAccountsId;

import java.util.List;

/** Port for storing import rules. */
public interface ImportRuleRepository extends Repository<ImportRule, ImportRuleId> {

    /** Every rule in one set of books, enabled or not. */
    List<ImportRule> findByChart(ChartOfAccountsId chartId);

    void delete(ImportRuleId id);
}
