package io.joshuasalcedo.accounting.application;

import io.joshuasalcedo.accounting.domain.DomainEvent;
import io.joshuasalcedo.accounting.domain.contact.agent.Agent;
import io.joshuasalcedo.accounting.domain.contact.agent.AgentId;
import io.joshuasalcedo.accounting.domain.contact.customer.Customer;
import io.joshuasalcedo.accounting.domain.contact.customer.CustomerId;
import io.joshuasalcedo.accounting.domain.contact.principal.Principal;
import io.joshuasalcedo.accounting.domain.contact.principal.PrincipalId;
import io.joshuasalcedo.accounting.domain.core.account.AccountId;
import io.joshuasalcedo.accounting.domain.income.invoice.Invoice;
import io.joshuasalcedo.accounting.domain.income.invoice.InvoiceEvent;
import io.joshuasalcedo.accounting.domain.income.invoice.InvoiceId;
import io.joshuasalcedo.accounting.domain.income.invoice.Sale;
import io.joshuasalcedo.accounting.domain.income.payment.Payment;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Invoices to customers: entered, posted, paid, voided, the application choosing when (as for bills).
 * <p>
 * Each is one transaction, with what follows from it: the customer keeps track of the invoice; a posted invoice is
 * booked (owed by the customer: its income, what is owed to principals, its output VAT) and each principal whose goods
 * were sold keeps their share; a payment received is kept and booked; the sales agent earns by their plan (as the
 * invoice is posted, or as it is paid), and what they earn is booked; a voided invoice's booking is reversed, the
 * principals' shares and the agent's commission with it. The invoice's events are published once it all commits.
 */
public final class InvoiceService extends BusinessUseCase {

    public InvoiceService(AccountingPorts ports, BusinessPorts business, AccountingService accounting) {
        super(ports, business, accounting);
    }

    /**
     * Enters an invoice: owed by the customer once posted.
     *
     * @param agent   the sales agent who made the sale; null for none
     * @param dueDate null for the customer's terms
     */
    public Invoice enter(CustomerId customer, AgentId agent, String number, LocalDate date, LocalDate dueDate, List<Sale> sales) {
        return change(events -> {
            Invoice invoice = newInvoice(customer, agent, number, date, dueDate, sales);
            save(invoice, events);
            return invoice;
        });
    }

    /** Posts an entered invoice, its output VAT on the configured output VAT account. */
    public Invoice post(InvoiceId id) {
        return post(id, business.taxes().outputVat());
    }

    public Invoice post(InvoiceId id, AccountId outputVatAccount) {
        return change(events -> {
            Invoice invoice = invoice(id);
            invoice.post(outputVatAccount);
            save(invoice, events);
            return invoice;
        });
    }

    /** Enters and posts an invoice in one go. */
    public Invoice record(CustomerId customer, AgentId agent, String number, LocalDate date, LocalDate dueDate, List<Sale> sales) {
        return change(events -> {
            Invoice invoice = newInvoice(customer, agent, number, date, dueDate, sales);
            invoice.post(business.taxes().outputVat());
            save(invoice, events);
            return invoice;
        });
    }

    /** Records a payment received on a posted invoice, in full or in part, into {@code paidInto}. */
    public Payment receivePayment(InvoiceId id, LocalDate date, BigDecimal amount, AccountId paidInto) {
        return change(events -> {
            Invoice invoice = invoice(id);
            invoice.pay(date, amount, paidInto);
            return save(invoice, events).orElseThrow();
        });
    }

    /** Voids an invoice nothing was paid on; if it was posted, its booking (and what followed) is reversed. */
    public Invoice voidInvoice(InvoiceId id, LocalDate date, String reason) {
        Objects.requireNonNull(date, "date");
        return change(events -> {
            Invoice invoice = invoice(id);
            invoice.voidInvoice(date, reason);
            save(invoice, events);
            unbook(invoice.chartId(), invoice.postingKey(), date, "Invoice " + invoice.number() + " voided: " + reason);
            return invoice;
        });
    }

    // ---------- reading ----------

    public Optional<Invoice> find(InvoiceId id) {
        return business.invoices().findById(id);
    }

    public List<Invoice> invoicesOf(CustomerId customer) {
        return business.invoices().findByCustomer(customer);
    }

    public List<Payment> paymentsOf(InvoiceId invoice) {
        return business.invoicePayments().findByInvoice(invoice);
    }

    // ---------- what follows ----------

    private Invoice newInvoice(CustomerId customerId, AgentId agent, String number, LocalDate date, LocalDate dueDate, List<Sale> sales) {
        Customer customer = business.customers().findById(customerId).orElseThrow(() -> notFound("customer", customerId));
        if (agent != null && business.agents().findById(agent).isEmpty()) {
            throw notFound("agent", agent);
        }
        for (PrincipalId principal : principalsOf(sales)) {
            if (business.principals().findById(principal).isEmpty()) {
                throw notFound("principal", principal);
            }
        }
        LocalDate due = dueDate != null ? dueDate : date.plusDays(customer.termsDays());
        return Invoice.enter(customer, agent, number, date, due, sales);
    }

    /** Saves the invoice and does what its events call for; the payment it received, if any. */
    private Optional<Payment> save(Invoice invoice, List<DomainEvent> events) {
        business.invoices().save(invoice);
        Optional<Payment> received = Optional.empty();
        for (InvoiceEvent event : invoice.pullEvents()) {
            Customer customer = business.customers().findById(event.customerId()).orElseThrow(() -> notFound("customer", event.customerId()));
            customer.on(event);
            business.customers().save(customer);
            switch (event) {
                case InvoiceEvent.InvoicePosted posted -> book(invoice.chartId(), posted.posting());
                case InvoiceEvent.PaymentReceived paid -> {
                    Payment payment = Payment.of(paid);
                    business.invoicePayments().save(payment);
                    book(invoice.chartId(), payment.posting());
                    received = Optional.of(payment);
                }
                default -> {
                }
            }
            if (event instanceof InvoiceEvent.InvoicePosted || event instanceof InvoiceEvent.InvoiceVoided) {
                for (PrincipalId id : principalsOf(invoice.saleLines())) {
                    Principal principal = business.principals().findById(id).orElseThrow(() -> notFound("principal", id));
                    principal.on(event);
                    business.principals().save(principal);
                }
            }
            event.soldBy().ifPresent(agentId -> {
                Agent agent = business.agents().findById(agentId).orElseThrow(() -> notFound("agent", agentId));
                agent.on(event).ifPresent(commission -> book(invoice.chartId(), commission.posting()));
                business.agents().save(agent);
            });
            events.add(event);
        }
        return received;
    }

    private static Set<PrincipalId> principalsOf(List<Sale> sales) {
        Set<PrincipalId> principals = new LinkedHashSet<>();
        sales.forEach(s -> s.agency().ifPresent(a -> principals.add(a.principal())));
        return principals;
    }

    private Invoice invoice(InvoiceId id) {
        return business.invoices().findById(id).orElseThrow(() -> notFound("invoice", id));
    }
}
