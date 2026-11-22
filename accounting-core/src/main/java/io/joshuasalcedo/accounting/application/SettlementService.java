package io.joshuasalcedo.accounting.application;

import io.joshuasalcedo.accounting.domain.contact.agent.Agent;
import io.joshuasalcedo.accounting.domain.contact.agent.AgentId;
import io.joshuasalcedo.accounting.domain.contact.principal.Principal;
import io.joshuasalcedo.accounting.domain.contact.principal.PrincipalId;
import io.joshuasalcedo.accounting.domain.core.account.AccountId;
import io.joshuasalcedo.accounting.domain.income.commission.CommissionPayout;
import io.joshuasalcedo.accounting.domain.liability.payment.Remittance;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * Paying out what is owed from selling: a sales agent's commission, and a principal's share of what was sold for them.
 * Each is one transaction: the contact records it, and it is booked (owed no more, paid from the account given).
 */
public final class SettlementService extends BusinessUseCase {

    public SettlementService(AccountingPorts ports, BusinessPorts business, AccountingService accounting) {
        super(ports, business, accounting);
    }

    /** Pays a sales agent part or all of the commission they are owed. */
    public CommissionPayout payOut(AgentId id, LocalDate date, BigDecimal amount, AccountId paidFrom) {
        return change(events -> {
            Agent agent = business.agents().findById(id).orElseThrow(() -> notFound("agent", id));
            CommissionPayout payout = agent.pay(date, amount, paidFrom);
            business.agents().save(agent);
            book(agent.chartId(), payout.posting());
            return payout;
        });
    }

    /** Passes on to a principal part or all of what was collected for them. */
    public Remittance remit(PrincipalId id, LocalDate date, BigDecimal amount, AccountId paidFrom) {
        return change(events -> {
            Principal principal = business.principals().findById(id).orElseThrow(() -> notFound("principal", id));
            Remittance remittance = principal.remit(date, amount, paidFrom);
            business.principals().save(principal);
            book(principal.chartId(), remittance.posting());
            return remittance;
        });
    }
}
