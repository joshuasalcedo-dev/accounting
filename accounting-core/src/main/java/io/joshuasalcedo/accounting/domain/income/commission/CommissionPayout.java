package io.joshuasalcedo.accounting.domain.income.commission;

import io.joshuasalcedo.accounting.domain.contact.agent.AgentId;
import io.joshuasalcedo.accounting.domain.core.Tag;
import io.joshuasalcedo.accounting.domain.core.account.AccountId;
import io.joshuasalcedo.accounting.domain.core.account.ChartOfAccountsId;
import io.joshuasalcedo.accounting.domain.core.journal.Posting;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;

/**
 * Commission paid out to a sales agent: a fact, never changed. It books what was owed to the agent as paid from the
 * account the money left.
 *
 * @param number the agent's payout number, from 1
 */
public record CommissionPayout(ChartOfAccountsId chartId, AgentId agent, int number, LocalDate date, BigDecimal amount,
                               AccountId paidFrom, AccountId payableAccount) {

    public CommissionPayout {
        Objects.requireNonNull(chartId, "chartId");
        Objects.requireNonNull(agent, "agent");
        Objects.requireNonNull(date, "date");
        Objects.requireNonNull(amount, "amount");
        Objects.requireNonNull(paidFrom, "paidFrom");
        Objects.requireNonNull(payableAccount, "payableAccount");
        if (number < 1) {
            throw new IllegalArgumentException("Payouts are numbered from 1");
        }
        if (amount.signum() <= 0) {
            throw new IllegalArgumentException("A payout's amount must be positive: " + amount);
        }
    }

    public String postingKey() {
        return "commission-payout-" + agent.value() + "-" + number;
    }

    /** Dr what was owed to the agent, Cr the account paid from. */
    public Posting posting() {
        return new Posting(postingKey(), date, "Commission payout " + number, null,
                           List.of(Posting.Line.debit(payableAccount, amount), Posting.Line.credit(paidFrom, amount)),
                           List.of(Tag.of("agent", agent.value().toString())));
    }
}
