package io.joshuasalcedo.accounting.domain.income.payment;

import io.joshuasalcedo.accounting.domain.contact.customer.CustomerId;
import io.joshuasalcedo.accounting.domain.core.Tag;
import io.joshuasalcedo.accounting.domain.core.account.AccountId;
import io.joshuasalcedo.accounting.domain.core.account.ChartOfAccountsId;
import io.joshuasalcedo.accounting.domain.core.journal.Posting;
import io.joshuasalcedo.accounting.domain.income.invoice.InvoiceEvent;
import io.joshuasalcedo.accounting.domain.income.invoice.InvoiceId;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;

/**
 * Money received from a customer on one of their invoices. The invoice says it happened
 * ({@link InvoiceEvent.PaymentReceived}); the payment is what is kept: made from that event, never changed. It books
 * the money into the account it went to, off what the customer owed.
 */
public final class Payment {

    private final PaymentId id;
    private final ChartOfAccountsId chartId;
    private final InvoiceId invoice;
    private final CustomerId customer;
    private final String invoiceNumber;
    private final int number;
    private final LocalDate date;
    private final BigDecimal amount;
    private final AccountId paidInto;
    private final AccountId receivableAccount;

    private Payment(PaymentId id, ChartOfAccountsId chartId, InvoiceId invoice, CustomerId customer, String invoiceNumber, int number,
                    LocalDate date, BigDecimal amount, AccountId paidInto, AccountId receivableAccount) {
        this.id = Objects.requireNonNull(id, "id");
        this.chartId = Objects.requireNonNull(chartId, "chartId");
        this.invoice = Objects.requireNonNull(invoice, "invoice");
        this.customer = Objects.requireNonNull(customer, "customer");
        this.invoiceNumber = Objects.requireNonNull(invoiceNumber, "invoiceNumber");
        if (number < 1) {
            throw new IllegalArgumentException("Payments on an invoice are numbered from 1");
        }
        this.number = number;
        this.date = Objects.requireNonNull(date, "date");
        this.amount = Objects.requireNonNull(amount, "amount");
        if (amount.signum() <= 0) {
            throw new IllegalArgumentException("A payment's amount must be positive: " + amount);
        }
        this.paidInto = Objects.requireNonNull(paidInto, "paidInto");
        this.receivableAccount = Objects.requireNonNull(receivableAccount, "receivableAccount");
    }

    /** The payment an invoice says it received. */
    public static Payment of(InvoiceEvent.PaymentReceived received) {
        return new Payment(PaymentId.newId(), received.chartId(), received.id(), received.customerId(), received.number(),
                           received.payment(), received.date(), received.amount(), received.paidInto(), received.receivableAccount());
    }

    /** The key it is recorded under: the same as its invoice's {@code paymentKey}, so it is never booked twice. */
    public String postingKey() {
        return "invoice-" + invoice.value() + "-payment-" + number;
    }

    /** What it books: Dr the account the money went into, Cr the receivable account (owed no more). */
    public Posting posting() {
        return new Posting(postingKey(), date, "Payment " + number + " of invoice " + invoiceNumber, invoiceNumber,
                           List.of(Posting.Line.debit(paidInto, amount), Posting.Line.credit(receivableAccount, amount)),
                           List.of(Tag.of("customer", customer.value().toString()), Tag.of("invoice", invoice.value().toString())));
    }

    public PaymentId id() { return id; }
    public ChartOfAccountsId chartId() { return chartId; }
    public InvoiceId invoice() { return invoice; }
    public CustomerId customer() { return customer; }
    public String invoiceNumber() { return invoiceNumber; }
    /** Its number on its invoice, from 1. */
    public int number() { return number; }
    public LocalDate date() { return date; }
    public BigDecimal amount() { return amount; }
    public AccountId paidInto() { return paidInto; }
    public AccountId receivableAccount() { return receivableAccount; }

    public record Snapshot(PaymentId id, ChartOfAccountsId chartId, InvoiceId invoice, CustomerId customer, String invoiceNumber,
                           int number, LocalDate date, BigDecimal amount, AccountId paidInto, AccountId receivableAccount) {
    }

    public Snapshot snapshot() {
        return new Snapshot(id, chartId, invoice, customer, invoiceNumber, number, date, amount, paidInto, receivableAccount);
    }

    public static Payment restore(Snapshot s) {
        return new Payment(s.id(), s.chartId(), s.invoice(), s.customer(), s.invoiceNumber(), s.number(), s.date(), s.amount(),
                           s.paidInto(), s.receivableAccount());
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof Payment p && p.id.equals(id);
    }

    @Override
    public int hashCode() {
        return id.hashCode();
    }
}
