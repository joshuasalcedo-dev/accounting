package io.joshuasalcedo.accounting.domain.liability.bill;

import io.joshuasalcedo.accounting.domain.DomainIds;
import io.joshuasalcedo.accounting.domain.core.account.AccountId;
import io.joshuasalcedo.accounting.domain.liability.tax.VatRate;

import java.math.BigDecimal;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * What a bill records was spent: something that already happened (office supplies, a repair, stock bought), on the
 * account it belongs to, for its net amount and, when the vendor charges it, its input VAT. A fact: it is written
 * once, with its bill, and never changes; a wrong expense is corrected by voiding its bill.
 * <p>
 * Its account is an expense (supplies, repairs) or, for what the business keeps, an asset (inventory, equipment).
 */
public final class Expense {

    private final UUID id;
    private final String description;
    private final AccountId account;
    private final BigDecimal net;
    private final VatRate vat; // null when no VAT applies

    private Expense(UUID id, String description, AccountId account, BigDecimal net, VatRate vat) {
        this.id = Objects.requireNonNull(id, "id");
        Objects.requireNonNull(description, "description");
        if (description.isBlank()) {
            throw new IllegalArgumentException("An expense says what it was for");
        }
        this.description = description.strip();
        this.account = Objects.requireNonNull(account, "account");
        Objects.requireNonNull(net, "net");
        if (net.signum() <= 0) {
            throw new IllegalArgumentException("An expense's amount must be positive: " + net);
        }
        this.net = net;
        this.vat = vat;
    }

    /** An expense without VAT. */
    public static Expense of(String description, AccountId account, BigDecimal net) {
        return new Expense(DomainIds.next(), description, account, net, null);
    }

    /** An expense with input VAT on its net amount. */
    public static Expense withVat(String description, AccountId account, BigDecimal net, VatRate vat) {
        return new Expense(DomainIds.next(), description, account, net, Objects.requireNonNull(vat, "vat"));
    }

    /** Rebuilds a stored expense. */
    public static Expense restore(UUID id, String description, AccountId account, BigDecimal net, VatRate vat) {
        return new Expense(id, description, account, net, vat);
    }

    public UUID id() { return id; }
    public String description() { return description; }
    public AccountId account() { return account; }
    public BigDecimal net() { return net; }
    public Optional<VatRate> vatRate() { return Optional.ofNullable(vat); }

    /** Its input VAT; zero when none applies. */
    public BigDecimal vat() {
        return vat == null ? BigDecimal.ZERO : vat.of(net);
    }

    /** What is owed for it: net plus VAT. */
    public BigDecimal gross() {
        return net.add(vat());
    }

    /** What is kept of it. */
    public record Snapshot(UUID id, String description, AccountId account, BigDecimal net, VatRate vat) {
    }

    public Snapshot snapshot() {
        return new Snapshot(id, description, account, net, vat);
    }

    public static Expense restore(Snapshot s) {
        return new Expense(s.id(), s.description(), s.account(), s.net(), s.vat());
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof Expense e && e.id.equals(id);
    }

    @Override
    public int hashCode() {
        return id.hashCode();
    }
}
