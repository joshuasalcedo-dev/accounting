package io.joshuasalcedo.accounting.domain.liability.payment;

import io.joshuasalcedo.accounting.domain.contact.principal.PrincipalId;
import io.joshuasalcedo.accounting.domain.core.Tag;
import io.joshuasalcedo.accounting.domain.core.account.AccountId;
import io.joshuasalcedo.accounting.domain.core.account.ChartOfAccountsId;
import io.joshuasalcedo.accounting.domain.core.journal.Posting;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;

/**
 * Money passed on to a principal: what was collected on their behalf, owed to them, now paid. A fact, never changed.
 *
 * @param number the principal's remittance number, from 1
 */
public record Remittance(ChartOfAccountsId chartId, PrincipalId principal, int number, LocalDate date, BigDecimal amount,
                         AccountId paidFrom, AccountId dueAccount) {

    public Remittance {
        Objects.requireNonNull(chartId, "chartId");
        Objects.requireNonNull(principal, "principal");
        Objects.requireNonNull(date, "date");
        Objects.requireNonNull(amount, "amount");
        Objects.requireNonNull(paidFrom, "paidFrom");
        Objects.requireNonNull(dueAccount, "dueAccount");
        if (number < 1) {
            throw new IllegalArgumentException("Remittances are numbered from 1");
        }
        if (amount.signum() <= 0) {
            throw new IllegalArgumentException("A remittance's amount must be positive: " + amount);
        }
    }

    public String postingKey() {
        return "remittance-" + principal.value() + "-" + number;
    }

    /** Dr what was owed to the principal, Cr the account paid from (e.g. the client trust account). */
    public Posting posting() {
        return new Posting(postingKey(), date, "Remittance " + number, null,
                           List.of(Posting.Line.debit(dueAccount, amount), Posting.Line.credit(paidFrom, amount)),
                           List.of(Tag.of("principal", principal.value().toString())));
    }
}
