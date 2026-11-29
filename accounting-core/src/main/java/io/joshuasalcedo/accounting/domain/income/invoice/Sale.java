package io.joshuasalcedo.accounting.domain.income.invoice;

import io.joshuasalcedo.accounting.domain.DomainIds;
import io.joshuasalcedo.accounting.domain.contact.principal.PrincipalId;
import io.joshuasalcedo.accounting.domain.core.account.AccountId;
import io.joshuasalcedo.accounting.domain.liability.tax.VatRate;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * What an invoice records was sold: something that already happened, written once with its invoice and never changed.
 * <ul>
 *   <li>The business's own sale: its price is the business's income, on {@code account}, with output VAT when charged.</li>
 *   <li>A sale on behalf of a principal ({@link Agency}): the business sold as the principal's agent, so only its
 *       commission is income (on {@code account}); the rest of the price is the principal's, owed to them. It carries
 *       no VAT in these books: any VAT on it is the principal's, part of what is owed to them.</li>
 * </ul>
 */
public final class Sale {

    /**
     * Sold as a principal's agent.
     *
     * @param commissionPercent the business's commission, in percent of the price, e.g. 10
     * @param dueToPrincipal    the liability account what is owed to principals is kept on
     */
    public record Agency(PrincipalId principal, BigDecimal commissionPercent, AccountId dueToPrincipal) {
        public Agency {
            Objects.requireNonNull(principal, "principal");
            Objects.requireNonNull(commissionPercent, "commissionPercent");
            Objects.requireNonNull(dueToPrincipal, "dueToPrincipal");
            if (commissionPercent.signum() < 0 || commissionPercent.compareTo(BigDecimal.valueOf(100)) > 0) {
                throw new IllegalArgumentException("A commission is 0 to 100 percent: " + commissionPercent);
            }
        }
    }

    private final UUID id;
    private final String description;
    private final AccountId account;
    private final BigDecimal price;
    private final VatRate vat;    // null when no VAT is charged
    private final Agency agency;  // null for the business's own sale

    private Sale(UUID id, String description, AccountId account, BigDecimal price, VatRate vat, Agency agency) {
        this.id = Objects.requireNonNull(id, "id");
        Objects.requireNonNull(description, "description");
        if (description.isBlank()) {
            throw new IllegalArgumentException("A sale says what was sold");
        }
        this.description = description.strip();
        this.account = Objects.requireNonNull(account, "account");
        Objects.requireNonNull(price, "price");
        if (price.signum() <= 0) {
            throw new IllegalArgumentException("A sale's price must be positive: " + price);
        }
        this.price = price;
        if (vat != null && agency != null) {
            throw new IllegalArgumentException("A sale on a principal's behalf carries no VAT in these books: it is the principal's");
        }
        this.vat = vat;
        this.agency = agency;
    }

    /** The business's own sale, without VAT, its price income on {@code incomeAccount}. */
    public static Sale of(String description, AccountId incomeAccount, BigDecimal price) {
        return new Sale(DomainIds.next(), description, incomeAccount, price, null, null);
    }

    /** The business's own sale, with output VAT on its price. */
    public static Sale withVat(String description, AccountId incomeAccount, BigDecimal price, VatRate vat) {
        return new Sale(DomainIds.next(), description, incomeAccount, price, Objects.requireNonNull(vat, "vat"), null);
    }

    /** A sale on a principal's behalf: its commission income on {@code commissionIncomeAccount}, the rest owed to them. */
    public static Sale onBehalfOf(Agency agency, String description, AccountId commissionIncomeAccount, BigDecimal price) {
        return new Sale(DomainIds.next(), description, commissionIncomeAccount, price, null, Objects.requireNonNull(agency, "agency"));
    }

    /** Rebuilds a stored sale. */
    public static Sale restore(UUID id, String description, AccountId account, BigDecimal price, VatRate vat, Agency agency) {
        return new Sale(id, description, account, price, vat, agency);
    }

    /** The business's income from it: the price of its own sale, or its commission on a principal's. */
    public BigDecimal income() {
        return agency == null ? price
                : price.multiply(agency.commissionPercent()).divide(BigDecimal.valueOf(100), 2, RoundingMode.HALF_UP);
    }

    /** What of it is owed to the principal; zero for the business's own sale. */
    public BigDecimal dueToPrincipal() {
        return agency == null ? BigDecimal.ZERO : price.subtract(income());
    }

    /** Its output VAT; zero when none is charged. */
    public BigDecimal vat() {
        return vat == null ? BigDecimal.ZERO : vat.of(price);
    }

    /** What the customer owes for it: its price plus VAT. */
    public BigDecimal gross() {
        return price.add(vat());
    }

    public UUID id() { return id; }
    public String description() { return description; }
    /** Where its income goes: the income account, or the commission income account for a principal's sale. */
    public AccountId account() { return account; }
    public BigDecimal price() { return price; }
    public Optional<VatRate> vatRate() { return Optional.ofNullable(vat); }
    public Optional<Agency> agency() { return Optional.ofNullable(agency); }

    /** What is kept of it. */
    public record Snapshot(UUID id, String description, AccountId account, BigDecimal price, VatRate vat, Agency agency) {
    }

    public Snapshot snapshot() {
        return new Snapshot(id, description, account, price, vat, agency);
    }

    public static Sale restore(Snapshot s) {
        return new Sale(s.id(), s.description(), s.account(), s.price(), s.vat(), s.agency());
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof Sale s && s.id.equals(id);
    }

    @Override
    public int hashCode() {
        return id.hashCode();
    }
}
