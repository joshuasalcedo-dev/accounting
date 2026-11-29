package io.joshuasalcedo.accounting.domain.contact.customer;

import io.joshuasalcedo.accounting.domain.core.account.AccountId;
import io.joshuasalcedo.accounting.domain.core.account.ChartOfAccountsId;
import io.joshuasalcedo.accounting.domain.income.invoice.Invoice;
import io.joshuasalcedo.accounting.domain.income.invoice.InvoiceEvent;
import io.joshuasalcedo.accounting.domain.income.invoice.InvoiceId;
import io.joshuasalcedo.accounting.domain.income.invoice.Sale;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.UnaryOperator;

/**
 * Someone the business sells to. A contact: who they are (their terms, the receivable account their invoices are owed
 * on), and what happened with them, kept as it happens: each of their invoices, by reference, in its latest state.
 * What they owe, and what is overdue, follows from those. Their invoices raise the events; a customer only keeps
 * track ({@link #on}).
 */
public final class Customer {

    /**
     * One of the customer's invoices, as the customer knows it.
     *
     * @param balance what is still owed; zero until it is posted, once paid, or when voided
     */
    public record InvoiceReference(InvoiceId invoice, String number, LocalDate date, LocalDate dueDate, BigDecimal total,
                                   BigDecimal balance, Invoice.Status status) {

        public boolean isOverdue(LocalDate asOf) {
            return balance.signum() > 0 && asOf.isAfter(dueDate);
        }

        InvoiceReference with(Invoice.Status status, BigDecimal balance) {
            return new InvoiceReference(invoice, number, date, dueDate, total, balance, status);
        }
    }

    private final CustomerId id;
    private final ChartOfAccountsId chartId;
    private String name;
    private int termsDays;
    private AccountId receivableAccount;
    private final Map<InvoiceId, InvoiceReference> invoices = new LinkedHashMap<>();
    private long version;

    private Customer(CustomerId id, ChartOfAccountsId chartId, String name, int termsDays, AccountId receivableAccount) {
        this.id = Objects.requireNonNull(id, "id");
        this.chartId = Objects.requireNonNull(chartId, "chartId");
        this.name = requireName(name);
        this.termsDays = requireTerms(termsDays);
        this.receivableAccount = Objects.requireNonNull(receivableAccount, "receivableAccount");
    }

    /**
     * A new customer in the books.
     *
     * @param termsDays         days after an invoice's date that it falls due, e.g. 30
     * @param receivableAccount the accounts-receivable account their invoices are owed on
     */
    public static Customer create(ChartOfAccountsId chartId, String name, int termsDays, AccountId receivableAccount) {
        return new Customer(CustomerId.newId(), chartId, name, termsDays, receivableAccount);
    }

    public void rename(String newName) {
        this.name = requireName(newName);
    }

    public void changeTerms(int termsDays) {
        this.termsDays = requireTerms(termsDays);
    }

    public void changeReceivableAccount(AccountId receivableAccount) {
        this.receivableAccount = Objects.requireNonNull(receivableAccount, "receivableAccount");
    }

    /** Keeps track of one of their invoices. An event of another customer's invoice is refused. */
    public void on(InvoiceEvent event) {
        Objects.requireNonNull(event, "event");
        if (!event.customerId().equals(id)) {
            throw new IllegalArgumentException("Invoice " + event.id().value() + " is another customer's");
        }
        switch (event) {
            case InvoiceEvent.InvoiceEntered e -> {
                Invoice.Snapshot s = e.snapshot();
                BigDecimal total = s.sales().stream().map(x -> Sale.restore(x).gross()).reduce(BigDecimal.ZERO, BigDecimal::add);
                invoices.putIfAbsent(e.id(), new InvoiceReference(e.id(), s.number(), s.date(), s.dueDate(), total,
                                                                  BigDecimal.ZERO, Invoice.Status.ENTERED));
            }
            case InvoiceEvent.InvoicePosted e -> update(e.id(), r -> r.with(Invoice.Status.POSTED, r.total()));
            case InvoiceEvent.PaymentReceived e -> update(e.id(), r -> r.with(
                    e.balance().signum() == 0 ? Invoice.Status.PAID : Invoice.Status.PARTLY_PAID, e.balance()));
            case InvoiceEvent.InvoiceVoided e -> update(e.id(), r -> r.with(Invoice.Status.VOIDED, BigDecimal.ZERO));
        }
    }

    private void update(InvoiceId invoice, UnaryOperator<InvoiceReference> change) {
        InvoiceReference known = invoices.get(invoice);
        if (known == null) {
            throw new IllegalStateException("Invoice " + invoice.value() + " was never entered for " + name);
        }
        invoices.put(invoice, change.apply(known));
    }

    /** What they owe: what is still owed on their posted invoices. */
    public BigDecimal owes() {
        return invoices.values().stream().map(InvoiceReference::balance).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    public BigDecimal overdue(LocalDate asOf) {
        return invoices.values().stream().filter(i -> i.isOverdue(asOf)).map(InvoiceReference::balance)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    /** Their invoices with something still owed, oldest due first. */
    public List<InvoiceReference> openInvoices() {
        return invoices.values().stream().filter(i -> i.balance().signum() > 0)
                .sorted(Comparator.comparing(InvoiceReference::dueDate)).toList();
    }

    public Collection<InvoiceReference> invoices() {
        return List.copyOf(invoices.values());
    }

    public Optional<InvoiceReference> invoice(InvoiceId invoice) {
        return Optional.ofNullable(invoices.get(invoice));
    }

    public CustomerId id() { return id; }
    public ChartOfAccountsId chartId() { return chartId; }
    public String name() { return name; }
    public int termsDays() { return termsDays; }
    public AccountId receivableAccount() { return receivableAccount; }
    public long version() { return version; }

    public record Snapshot(CustomerId id, ChartOfAccountsId chartId, String name, int termsDays, AccountId receivableAccount,
                           List<InvoiceReference> invoices, long version) {
    }

    public Snapshot snapshot() {
        return new Snapshot(id, chartId, name, termsDays, receivableAccount, List.copyOf(invoices.values()), version);
    }

    public static Customer restore(Snapshot s) {
        Customer c = new Customer(s.id(), s.chartId(), s.name(), s.termsDays(), s.receivableAccount());
        s.invoices().forEach(i -> c.invoices.put(i.invoice(), i));
        c.version = s.version();
        return c;
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof Customer c && c.id.equals(id);
    }

    @Override
    public int hashCode() {
        return id.hashCode();
    }

    private static String requireName(String name) {
        Objects.requireNonNull(name, "name");
        if (name.isBlank()) {
            throw new IllegalArgumentException("A customer needs a name");
        }
        return name.strip();
    }

    private static int requireTerms(int days) {
        if (days < 0) {
            throw new IllegalArgumentException("Payment terms are 0 or more days: " + days);
        }
        return days;
    }
}
