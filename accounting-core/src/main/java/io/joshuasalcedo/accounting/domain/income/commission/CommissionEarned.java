package io.joshuasalcedo.accounting.domain.income.commission;

import io.joshuasalcedo.accounting.domain.contact.agent.AgentId;
import io.joshuasalcedo.accounting.domain.core.Tag;
import io.joshuasalcedo.accounting.domain.core.account.AccountId;
import io.joshuasalcedo.accounting.domain.core.account.ChartOfAccountsId;
import io.joshuasalcedo.accounting.domain.core.journal.Posting;
import io.joshuasalcedo.accounting.domain.income.invoice.InvoiceId;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;

/**
 * A commission a sales agent earned on a sale (or lost, when the sale was voided): a fact, made by the agent's plan from
 * the invoice's events and never changed. Earned, it books the commission as an expense owed to the agent; clawed back,
 * the reverse.
 *
 * @param key      unique in the books for what caused it; also the key it is recorded under
 * @param clawback true when it takes back what was earned on a voided sale
 */
public record CommissionEarned(String key, ChartOfAccountsId chartId, AgentId agent, InvoiceId invoice, String invoiceNumber,
                               LocalDate date, BigDecimal amount, boolean clawback, AccountId expenseAccount,
                               AccountId payableAccount) {

    public CommissionEarned {
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(chartId, "chartId");
        Objects.requireNonNull(agent, "agent");
        Objects.requireNonNull(invoice, "invoice");
        Objects.requireNonNull(invoiceNumber, "invoiceNumber");
        Objects.requireNonNull(date, "date");
        Objects.requireNonNull(amount, "amount");
        Objects.requireNonNull(expenseAccount, "expenseAccount");
        Objects.requireNonNull(payableAccount, "payableAccount");
        if (amount.signum() <= 0) {
            throw new IllegalArgumentException("A commission's amount must be positive: " + amount);
        }
    }

    /** What it does to what the agent is owed: plus when earned, minus when clawed back. */
    public BigDecimal signedAmount() {
        return clawback ? amount.negate() : amount;
    }

    /** Earned: Dr the commission expense, Cr what is owed to the agent. Clawed back: the reverse. */
    public Posting posting() {
        List<Posting.Line> lines = clawback
                ? List.of(Posting.Line.debit(payableAccount, amount), Posting.Line.credit(expenseAccount, amount))
                : List.of(Posting.Line.debit(expenseAccount, amount), Posting.Line.credit(payableAccount, amount));
        return new Posting(key, date, (clawback ? "Commission taken back on invoice " : "Commission on invoice ") + invoiceNumber,
                           invoiceNumber, lines,
                           List.of(Tag.of("agent", agent.value().toString()), Tag.of("invoice", invoice.value().toString())));
    }
}
