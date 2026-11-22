package io.joshuasalcedo.accounting.application.repository;

import io.joshuasalcedo.accounting.domain.contact.agent.Agent;
import io.joshuasalcedo.accounting.domain.contact.agent.AgentId;
import io.joshuasalcedo.accounting.domain.core.account.ChartOfAccountsId;

import java.util.List;

/** Port for storing sales agents. */
public interface AgentRepository extends Repository<Agent, AgentId> {
    /** Every agent in one set of books, by name. */
    List<Agent> findByChart(ChartOfAccountsId chartId);
}
