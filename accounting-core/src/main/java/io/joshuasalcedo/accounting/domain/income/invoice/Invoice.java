package io.joshuasalcedo.accounting.domain.income.invoice;

import io.joshuasalcedo.accounting.domain.Aggregate;
import io.joshuasalcedo.accounting.domain.DomainClock;
import io.joshuasalcedo.accounting.domain.contact.agent.AgentId;
import io.joshuasalcedo.accounting.domain.contact.customer.Customer;
import io.joshuasalcedo.accounting.domain.contact.customer.CustomerId;
import io.joshuasalcedo.accounting.domain.core.Tag;
import io.joshuasalcedo.accounting.domain.core.account.AccountId;
import io.joshuasalcedo.accounting.domain.core.account.ChartOfAccountsId;
import io.joshuasalcedo.accounting.domain.core.journal.Posting;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * An invoice to a customer: what they owe for what was sold to them, and its life until it is paid.
 * <p>
 * Its {@link Sale}s are what happened, written once with it: the business's own sales, and sales it made as a
 * principal's agent (only its commission is its income; the rest is owed to the principal). The invoice is what goes
 * on: entered, posted (booked: owed by the customer), paid in one or more payments, or voided. Each step raises an
 * {@link InvoiceEvent} that says what follows: what to book, what a principal is owed, what a sales agent earned. When
 * to post is the application's choice.
 */
public final class Invoice extends Aggregate<InvoiceId, InvoiceEvent> {

    /** Where an invoice is in its life. */
    public enum Status { ENTERED, POSTED, PARTLY_PAID, PAID, VOIDED }

    /** A payment received on this invoice. */
    public record Received(int number, LocalDate date, BigDecimal amount, AccountId paidInto) {
    }

    private final ChartOfAccountsId chartId;
    private final CustomerId customerId;
    private final AgentId agent; // null when no sales agent made the sale
    private final String number;
    private final LocalDate date;
    private final LocalDate dueDate;
    private final AccountId receivableAccount;
    private final List<Sale> sales;
    private final List<Received> payments = new ArrayList<>();
    private Status status = Status.ENTERED;
    private String voidReason;

    private Invoice(InvoiceId id, ChartOfAccountsId chartId, CustomerId customerId, AgentId agent, String number, LocalDate date,
                    LocalDate dueDate, AccountId receivableAccount, List<Sale> sales) {
        super(id);
        this.chartId = Objects.requireNonNull(chartId, "chartId");
        this.customerId = Objects.requireNonNull(customerId, "customerId");
        this.agent = agent;
        Objects.requireNonNull(number, "number");
        if (number.isBlank()) {
            throw new IllegalArgumentException("An invoice needs its number");
        }
        this.number = number.strip();
        this.date = Objects.requireNonNull(date, "date");
        this.dueDate = Objects.requireNonNull(dueDate, "dueDate");
        if (dueDate.isBefore(date)) {
            throw new IllegalArgumentException("An invoice cannot fall due before its date");
        }
        this.receivableAccount = Objects.requireNonNull(receivableAccount, "receivableAccount");
        this.sales = List.copyOf(Objects.requireNonNull(sales, "sales"));
        if (this.sales.isEmpty()) {
            throw new IllegalArgumentException("An invoice records at least one sale");
        }
    }

    /** An invoice to a customer, owed on their receivable account, due after their terms. */
    public static Invoice enter(Customer customer, String number, LocalDate date, List<Sale> sales) {
        return enter(customer, null, number, date, date.plusDays(customer.termsDays()), sales);
    }

    /**
     * An invoice for a sale a sales agent made, with its own due date.
     *
     * @param agent who made the sale (they may earn a commission on it); null for none
     */
    public static Invoice enter(Customer customer, AgentId agent, String number, LocalDate date, LocalDate dueDate,
                                List<Sale> sales) {
        Objects.requireNonNull(customer, "customer");
        Invoice invoice = new Invoice(InvoiceId.newId(), customer.chartId(), customer.id(), agent, number, date, dueDate,
                                      customer.receivableAccount(), sales);
        invoice.recordEvent(new InvoiceEvent.InvoiceEntered(invoice.id(), invoice.chartId, invoice.customerId, agent,
                                                            invoice.snapshot(), DomainClock.now()));
        return invoice;
    }

    // ---------- its life ----------

    /**
     * Posts it: its {@link #posting} is to be booked, and principals are owed their shares.
     *
     * @param outputVatAccount where its output VAT goes (a liability: owed); may be null when it has none
     */
    public Posting post(AccountId outputVatAccount) {
        requireStatus("be posted", Status.ENTERED);
        Posting posting = posting(outputVatAccount);
        status = Status.POSTED;
        recordEvent(new InvoiceEvent.InvoicePosted(id(), chartId, customerId, agent, number, date, total(), sales(), income(),
                                                   principalShares(), posting, DomainClock.now()));
        return posting;
    }

    /** Records a payment received on it, in full or in part. Refused for more than is still owed. */
    public Received pay(LocalDate on, BigDecimal amount, AccountId paidInto) {
        requireStatus("be paid", Status.POSTED, Status.PARTLY_PAID);
        Objects.requireNonNull(on, "on");
        Objects.requireNonNull(paidInto, "paidInto");
        Objects.requireNonNull(amount, "amount");
        if (amount.signum() <= 0) {
            throw new IllegalArgumentException("A payment's amount must be positive: " + amount);
        }
        if (amount.compareTo(balance()) > 0) {
            throw new IllegalArgumentException("Invoice " + number + " has " + balance() + " left to pay, not " + amount);
        }
        if (on.isBefore(date)) {
            throw new IllegalArgumentException("An invoice cannot be paid before its date");
        }
        BigDecimal paidBefore = paid();
        Received received = new Received(payments.size() + 1, on, amount, paidInto);
        payments.add(received);
        status = balance().signum() == 0 ? Status.PAID : Status.PARTLY_PAID;
        recordEvent(new InvoiceEvent.PaymentReceived(id(), chartId, customerId, agent, number, received.number(), on, amount, paidInto,
                                                 receivableAccount, paidBefore, total(), sales(), income(), balance(),
                                                 DomainClock.now()));
        return received;
    }

    /** Voids it, as of {@code on}: no longer owed. Refused once anything was paid on it. */
    public void voidInvoice(LocalDate on, String reason) {
        requireStatus("be voided", Status.ENTERED, Status.POSTED);
        Objects.requireNonNull(on, "on");
        Objects.requireNonNull(reason, "reason");
        if (reason.isBlank()) {
            throw new IllegalArgumentException("Say why the invoice is voided");
        }
        boolean wasPosted = status == Status.POSTED;
        status = Status.VOIDED;
        voidReason = reason.strip();
        recordEvent(new InvoiceEvent.InvoiceVoided(id(), chartId, customerId, agent, number, on, wasPosted, voidReason,
                                                   DomainClock.now()));
    }

    // ---------- what it books ----------

    public String postingKey() {
        return "invoice-" + id().value();
    }

    public String paymentKey(int payment) {
        return postingKey() + "-payment-" + payment;
    }

    /**
     * What it books: the total owed by the customer on their receivable account; each sale's income on its account
     * (its price, or its commission); what is owed to principals; and the output VAT.
     */
    public Posting posting(AccountId outputVatAccount) {
        List<Posting.Line> lines = new ArrayList<>();
        lines.add(Posting.Line.debit(receivableAccount, total()));
        for (Sale s : sales) {
            if (s.income().signum() > 0) {
                lines.add(Posting.Line.credit(s.account(), s.income()));
            }
            s.agency().ifPresent(a -> {
                if (s.dueToPrincipal().signum() > 0) {
                    lines.add(Posting.Line.credit(a.dueToPrincipal(), s.dueToPrincipal()));
                }
            });
        }
        BigDecimal vat = vat();
        if (vat.signum() > 0) {
            lines.add(Posting.Line.credit(Objects.requireNonNull(outputVatAccount, "this invoice has output VAT: give its account"), vat));
        }
        return new Posting(postingKey(), date, "Invoice " + number, number, lines, tags());
    }

    /** The tags its postings carry: the customer, the invoice, and the sales agent when there is one. */
    public List<Tag> tags() {
        List<Tag> tags = new ArrayList<>(List.of(Tag.of("customer", customerId.value().toString()),
                                                 Tag.of("invoice", id().value().toString())));
        if (agent != null) {
            tags.add(Tag.of("agent", agent.value().toString()));
        }
        return tags;
    }

    /** What of it is owed to each principal. */
    public List<InvoiceEvent.PrincipalShare> principalShares() {
        Map<String, InvoiceEvent.PrincipalShare> byPrincipal = new LinkedHashMap<>();
        for (Sale s : sales) {
            s.agency().ifPresent(a -> byPrincipal.merge(a.principal().value() + "|" + a.dueToPrincipal().value(),
                    new InvoiceEvent.PrincipalShare(a.principal(), s.dueToPrincipal(), a.dueToPrincipal()),
                    (x, y) -> new InvoiceEvent.PrincipalShare(x.principal(), x.amount().add(y.amount()), x.account())));
        }
        return List.copyOf(byPrincipal.values());
    }

    // ---------- reading ----------

    /** The price of what was sold, before VAT. */
    public BigDecimal sales() {
        return sum(Sale::price);
    }

    /** The business's own income from it: its own sales' prices and its commissions on principals' sales. */
    public BigDecimal income() {
        return sum(Sale::income);
    }

    public BigDecimal vat() {
        return sum(Sale::vat);
    }

    /** What the customer owes for it in all. */
    public BigDecimal total() {
        return sum(Sale::gross);
    }

    public BigDecimal paid() {
        return payments.stream().map(Received::amount).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    /** What is still owed on it; zero once paid or voided. */
    public BigDecimal balance() {
        return status == Status.VOIDED ? BigDecimal.ZERO : total().subtract(paid());
    }

    public boolean isOverdue(LocalDate asOf) {
        return (status == Status.POSTED || status == Status.PARTLY_PAID) && asOf.isAfter(dueDate);
    }

    private BigDecimal sum(java.util.function.Function<Sale, BigDecimal> amount) {
        return sales.stream().map(amount).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    public ChartOfAccountsId chartId() { return chartId; }
    public CustomerId customerId() { return customerId; }
    public Optional<AgentId> agent() { return Optional.ofNullable(agent); }
    public String number() { return number; }
    public LocalDate date() { return date; }
    public LocalDate dueDate() { return dueDate; }
    public AccountId receivableAccount() { return receivableAccount; }
    public List<Sale> saleLines() { return sales; }
    public List<Received> payments() { return List.copyOf(payments); }
    public Status status() { return status; }
    public Optional<String> voidReason() { return Optional.ofNullable(voidReason); }

    private void requireStatus(String what, Status... allowed) {
        for (Status s : allowed) {
            if (status == s) {
                return;
            }
        }
        throw new IllegalStateException("Invoice " + number + " is " + status.name().toLowerCase().replace('_', ' ') + ": it cannot " + what);
    }

    // ---------- storage ----------

    public record Snapshot(InvoiceId id, ChartOfAccountsId chartId, CustomerId customerId, AgentId agent, String number,
                           LocalDate date, LocalDate dueDate, AccountId receivableAccount, List<Sale.Snapshot> sales,
                           List<Received> payments, Status status, String voidReason, long version) {
    }

    public Snapshot snapshot() {
        return new Snapshot(id(), chartId, customerId, agent, number, date, dueDate, receivableAccount,
                            sales.stream().map(Sale::snapshot).toList(), payments(), status,
                            voidReason, version());
    }

    public static Invoice restore(Snapshot s) {
        Invoice invoice = new Invoice(s.id(), s.chartId(), s.customerId(), s.agent(), s.number(), s.date(), s.dueDate(),
                                      s.receivableAccount(), s.sales().stream().map(Sale::restore).toList());
        invoice.payments.addAll(s.payments());
        invoice.status = s.status();
        invoice.voidReason = s.voidReason();
        invoice.restoreVersion(s.version());
        return invoice;
    }
}
