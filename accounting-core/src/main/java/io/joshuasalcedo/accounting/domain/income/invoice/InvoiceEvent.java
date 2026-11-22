package io.joshuasalcedo.accounting.domain.income.invoice;

import io.joshuasalcedo.accounting.domain.CreatedEvent;
import io.joshuasalcedo.accounting.domain.DomainEvent;
import io.joshuasalcedo.accounting.domain.contact.agent.AgentId;
import io.joshuasalcedo.accounting.domain.contact.customer.CustomerId;
import io.joshuasalcedo.accounting.domain.contact.principal.PrincipalId;
import io.joshuasalcedo.accounting.domain.core.account.AccountId;
import io.joshuasalcedo.accounting.domain.core.account.ChartOfAccountsId;
import io.joshuasalcedo.accounting.domain.core.journal.Posting;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

/** Events about invoices. */
public sealed interface InvoiceEvent extends DomainEvent {
    InvoiceId id();

    ChartOfAccountsId chartId();

    CustomerId customerId();

    /** The sales agent who made the sale; null when none. */
    AgentId agent();

    default Optional<AgentId> soldBy() {
        return Optional.ofNullable(agent());
    }

    /** What of an invoice is a principal's: owed to them, on {@code account}, once it is posted. */
    record PrincipalShare(PrincipalId principal, BigDecimal amount, AccountId account) {
    }

    /** An invoice was entered: not in the books yet. */
    record InvoiceEntered(InvoiceId id, ChartOfAccountsId chartId, CustomerId customerId, AgentId agent,
                          Invoice.Snapshot snapshot, Instant occurredAt)
            implements InvoiceEvent, CreatedEvent<InvoiceId, Invoice.Snapshot> {
    }

    /**
     * An invoice was posted: its {@code posting} is to be booked.
     *
     * @param sales      the price of what was sold, in all (before VAT): what a commission "on the sale" is a percent of
     * @param income     the business's own income from it: its own sales, plus its commission on principals' sales
     * @param principals what of it is owed to each principal
     */
    record InvoicePosted(InvoiceId id, ChartOfAccountsId chartId, CustomerId customerId, AgentId agent, String number,
                         LocalDate date, BigDecimal total, BigDecimal sales, BigDecimal income, List<PrincipalShare> principals,
                         Posting posting, Instant occurredAt) implements InvoiceEvent {
    }

    /**
     * A payment was received on an invoice, in part or in full: the invoice's {@code Payment} is to be recorded and
     * booked (into {@code paidInto}, off the receivable account).
     *
     * @param payment    the payment's number on this invoice, from 1
     * @param paidBefore what was paid on it before this payment
     * @param total      what the invoice is for in all
     * @param sales      as in {@link InvoicePosted}
     * @param income     as in {@link InvoicePosted}
     * @param balance    what is still owed on it after this payment
     */
    record PaymentReceived(InvoiceId id, ChartOfAccountsId chartId, CustomerId customerId, AgentId agent, String number,
                       int payment, LocalDate date, BigDecimal amount, AccountId paidInto, AccountId receivableAccount,
                       BigDecimal paidBefore, BigDecimal total, BigDecimal sales, BigDecimal income, BigDecimal balance,
                       Instant occurredAt) implements InvoiceEvent {
    }

    /** An invoice was voided; {@code wasPosted} when its posting (and whatever followed from it) is to be reversed. */
    record InvoiceVoided(InvoiceId id, ChartOfAccountsId chartId, CustomerId customerId, AgentId agent, String number,
                         LocalDate date, boolean wasPosted, String reason, Instant occurredAt) implements InvoiceEvent {
    }
}
