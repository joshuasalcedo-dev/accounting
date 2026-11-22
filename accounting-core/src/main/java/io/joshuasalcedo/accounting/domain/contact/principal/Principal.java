package io.joshuasalcedo.accounting.domain.contact.principal;

import io.joshuasalcedo.accounting.domain.core.account.AccountId;
import io.joshuasalcedo.accounting.domain.core.account.ChartOfAccountsId;
import io.joshuasalcedo.accounting.domain.income.invoice.InvoiceEvent;
import io.joshuasalcedo.accounting.domain.income.invoice.InvoiceId;
import io.joshuasalcedo.accounting.domain.liability.payment.Remittance;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Someone the business sells for, as their agent, on commission. A contact: who they are and the account what is owed
 * to them is kept on, and what happened with them, kept as it happens: their share of each sale made for them, and each
 * remittance. What the business owes them follows. The invoices raise the events; a principal only keeps track
 * ({@link #on}).
 */
public final class Principal {

    /** Their share of one invoice: what of it is theirs. */
    public record Share(InvoiceId invoice, String number, LocalDate date, BigDecimal amount) {
    }

    private final PrincipalId id;
    private final ChartOfAccountsId chartId;
    private String name;
    private AccountId dueAccount;
    private final Map<InvoiceId, Share> shares = new LinkedHashMap<>();
    private final List<Remittance> remittances = new ArrayList<>();
    private long version;

    private Principal(PrincipalId id, ChartOfAccountsId chartId, String name, AccountId dueAccount) {
        this.id = Objects.requireNonNull(id, "id");
        this.chartId = Objects.requireNonNull(chartId, "chartId");
        this.name = requireName(name);
        this.dueAccount = Objects.requireNonNull(dueAccount, "dueAccount");
    }

    /**
     * A new principal in the books.
     *
     * @param dueAccount the liability account what is owed to them is kept on, e.g. "Due to principals"
     */
    public static Principal create(ChartOfAccountsId chartId, String name, AccountId dueAccount) {
        return new Principal(PrincipalId.newId(), chartId, name, dueAccount);
    }

    public void rename(String newName) {
        this.name = requireName(newName);
    }

    /** Keeps track of their share of an invoice: owed once it is posted, no longer once it is voided. */
    public void on(InvoiceEvent event) {
        Objects.requireNonNull(event, "event");
        switch (event) {
            case InvoiceEvent.InvoicePosted p -> {
                BigDecimal theirs = p.principals().stream().filter(s -> s.principal().equals(id))
                        .map(InvoiceEvent.PrincipalShare::amount).reduce(BigDecimal.ZERO, BigDecimal::add);
                if (theirs.signum() > 0) {
                    shares.putIfAbsent(p.id(), new Share(p.id(), p.number(), p.date(), theirs));
                }
            }
            case InvoiceEvent.InvoiceVoided v when v.wasPosted() -> shares.remove(v.id());
            default -> {
            }
        }
    }

    /** Pays them part or all of what they are owed. Refused for more than that. */
    public Remittance remit(LocalDate date, BigDecimal amount, AccountId paidFrom) {
        Objects.requireNonNull(amount, "amount");
        if (amount.compareTo(owed()) > 0) {
            throw new IllegalArgumentException(name + " is owed " + owed() + ", not " + amount);
        }
        Remittance r = new Remittance(chartId, id, remittances.size() + 1, date, amount, paidFrom, dueAccount);
        remittances.add(r);
        return r;
    }

    /** What was collected for them in all. */
    public BigDecimal collected() {
        return shares.values().stream().map(Share::amount).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    public BigDecimal remitted() {
        return remittances.stream().map(Remittance::amount).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    /** What the business owes them: collected for them, less remitted. */
    public BigDecimal owed() {
        return collected().subtract(remitted());
    }

    public List<Share> shares() { return List.copyOf(shares.values()); }
    public List<Remittance> remittances() { return List.copyOf(remittances); }
    public PrincipalId id() { return id; }
    public ChartOfAccountsId chartId() { return chartId; }
    public String name() { return name; }
    public AccountId dueAccount() { return dueAccount; }
    public long version() { return version; }

    public record Snapshot(PrincipalId id, ChartOfAccountsId chartId, String name, AccountId dueAccount, List<Share> shares,
                           List<Remittance> remittances, long version) {
    }

    public Snapshot snapshot() {
        return new Snapshot(id, chartId, name, dueAccount, shares(), remittances(), version);
    }

    public static Principal restore(Snapshot s) {
        Principal p = new Principal(s.id(), s.chartId(), s.name(), s.dueAccount());
        s.shares().forEach(x -> p.shares.put(x.invoice(), x));
        p.remittances.addAll(s.remittances());
        p.version = s.version();
        return p;
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof Principal p && p.id.equals(id);
    }

    @Override
    public int hashCode() {
        return id.hashCode();
    }

    private static String requireName(String name) {
        Objects.requireNonNull(name, "name");
        if (name.isBlank()) {
            throw new IllegalArgumentException("A principal needs a name");
        }
        return name.strip();
    }
}
