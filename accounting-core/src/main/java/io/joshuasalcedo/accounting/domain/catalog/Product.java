package io.joshuasalcedo.accounting.domain.catalog;

import io.joshuasalcedo.accounting.domain.Aggregate;
import io.joshuasalcedo.accounting.domain.DomainClock;
import io.joshuasalcedo.accounting.domain.contact.vendor.VendorId;
import io.joshuasalcedo.accounting.domain.core.account.AccountId;
import io.joshuasalcedo.accounting.domain.core.account.ChartOfAccountsId;
import io.joshuasalcedo.accounting.domain.liability.tax.VatRate;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Something in the business's catalog: what it sells, and buys to sell or to make what it sells. Its {@link ProductForm}
 * says what it is (stocked goods, a service, something digital, something manufactured from a recipe) and so what
 * happens when it is bought and sold. Every product has its income account and its cost-of-goods-sold account, and may
 * come from one or more suppliers, and carries whatever attributes the business adds to it (colour, size, brand, ...).
 * How much of it is in stock is not the product's: that is inventory's.
 */
public final class Product extends Aggregate<ProductId, ProductEvent> {

    /** Whether it is still offered. */
    public enum Status {
        ACTIVE,
        /** No longer sold or bought; kept for what was sold and bought before. */
        DISCONTINUED
    }

    /**
     * A supplier it is bought from.
     *
     * @param supplierCode the supplier's own code for it; null when they have none
     * @param lastCost     what one cost from them last time; null when not bought yet
     * @param preferred    the supplier to buy it from first
     */
    public record Supply(VendorId vendor, String supplierCode, BigDecimal lastCost, boolean preferred) {
        public Supply {
            Objects.requireNonNull(vendor, "vendor");
            supplierCode = supplierCode == null || supplierCode.isBlank() ? null : supplierCode.strip();
            if (lastCost != null && lastCost.signum() < 0) {
                throw new IllegalArgumentException("A cost cannot be negative: " + lastCost);
            }
        }
    }

    private final ChartOfAccountsId chartId;
    private String code;
    private String name;
    private ProductForm form;
    private AccountId incomeAccount;
    private AccountId cogsAccount;
    private BigDecimal price;     // null when it has no list price
    private VatRate vat;          // null when sold without VAT
    private final List<Supply> suppliers = new ArrayList<>();
    /** The business's own attributes, by name, in the order added: colour, size, brand, ... */
    private final Map<String, String> attributes = new LinkedHashMap<>();
    private Status status = Status.ACTIVE;

    /** The longest attribute name allowed. */
    public static final int MAX_ATTRIBUTE_NAME = 100;
    /** The longest attribute value allowed. */
    public static final int MAX_ATTRIBUTE_VALUE = 1000;

    private Product(ProductId id, ChartOfAccountsId chartId, String code, String name, ProductForm form, AccountId incomeAccount,
                    AccountId cogsAccount, BigDecimal price, VatRate vat) {
        super(id);
        this.chartId = Objects.requireNonNull(chartId, "chartId");
        this.code = requireText(code, "A product needs its code");
        this.name = requireText(name, "A product needs its name");
        this.form = Objects.requireNonNull(form, "form");
        this.incomeAccount = Objects.requireNonNull(incomeAccount, "incomeAccount");
        this.cogsAccount = Objects.requireNonNull(cogsAccount, "cogsAccount");
        this.price = requirePrice(price);
        this.vat = vat;
    }

    /**
     * A new product in the catalog.
     *
     * @param code          its code (SKU), unique in the catalog
     * @param incomeAccount where its sales go
     * @param cogsAccount   where what it cost goes when it is sold (for a service: what delivering it costs)
     * @param price         its list price before VAT; null for none
     * @param vat           the VAT it is sold with; null for none
     */
    public static Product create(ChartOfAccountsId chartId, String code, String name, ProductForm form, AccountId incomeAccount,
                                 AccountId cogsAccount, BigDecimal price, VatRate vat) {
        Product p = new Product(ProductId.newId(), chartId, code, name, form, incomeAccount, cogsAccount, price, vat);
        p.recordEvent(new ProductEvent.ProductCreated(p.id(), chartId, p.snapshot(), DomainClock.now()));
        return p;
    }

    // ---------- changes ----------

    public void rename(String code, String name) {
        requireActive("be renamed");
        this.code = requireText(code, "A product needs its code");
        this.name = requireText(name, "A product needs its name");
        changed();
    }

    /** A new list price and VAT, for sales from now on. */
    public void reprice(BigDecimal price, VatRate vat) {
        requireActive("be repriced");
        this.price = requirePrice(price);
        this.vat = vat;
        changed();
    }

    public void changeAccounts(AccountId incomeAccount, AccountId cogsAccount) {
        requireActive("change its accounts");
        this.incomeAccount = Objects.requireNonNull(incomeAccount, "incomeAccount");
        this.cogsAccount = Objects.requireNonNull(cogsAccount, "cogsAccount");
        changed();
    }

    /** A new recipe for a manufactured product, from its day on; what was made before keeps its recipe. */
    public void addRecipe(ProductForm.Recipe recipe) {
        requireActive("get a recipe");
        if (!(form instanceof ProductForm.Manufactured made)) {
            throw new IllegalStateException(name + " is not manufactured: it has no recipe");
        }
        if (recipe.components().stream().anyMatch(c -> c.product().equals(id()))) {
            throw new IllegalArgumentException(name + " cannot be one of its own components");
        }
        this.form = made.withRecipe(recipe);
        changed();
    }

    /** Links a supplier it is bought from, or changes what is known of one already linked. One supplier is preferred. */
    public void linkSupplier(Supply supply) {
        Objects.requireNonNull(supply, "supply");
        suppliers.removeIf(s -> s.vendor().equals(supply.vendor()));
        if (supply.preferred()) {
            suppliers.replaceAll(s -> new Supply(s.vendor(), s.supplierCode(), s.lastCost(), false));
        }
        suppliers.add(supply);
        changed();
    }

    public void unlinkSupplier(VendorId vendor) {
        if (suppliers.removeIf(s -> s.vendor().equals(vendor))) {
            changed();
        }
    }

    /** Records what one cost from a supplier when it was last bought from them. */
    public void boughtAt(VendorId vendor, BigDecimal cost) {
        Supply known = suppliers.stream().filter(s -> s.vendor().equals(vendor)).findFirst()
                .orElse(new Supply(vendor, null, null, suppliers.isEmpty()));
        linkSupplier(new Supply(vendor, known.supplierCode(), Objects.requireNonNull(cost, "cost"), known.preferred()));
    }

    /** Sets one of its attributes, e.g. {@code colour = red}; a name already set gets the new value. */
    public void setAttribute(String name, String value) {
        requireActive("change its attributes");
        String key = requireText(name, "An attribute needs a name");
        if (key.length() > MAX_ATTRIBUTE_NAME) {
            throw new IllegalArgumentException("An attribute name is at most " + MAX_ATTRIBUTE_NAME + " characters: " + key);
        }
        Objects.requireNonNull(value, "value");
        if (value.length() > MAX_ATTRIBUTE_VALUE) {
            throw new IllegalArgumentException("An attribute value is at most " + MAX_ATTRIBUTE_VALUE + " characters");
        }
        if (!value.equals(attributes.put(key, value))) {
            changed();
        }
    }

    /** Sets several attributes at once, as one change. */
    public void setAttributes(Map<String, String> values) {
        requireActive("change its attributes");
        Objects.requireNonNull(values, "values");
        Map<String, String> before = new LinkedHashMap<>(attributes);
        try {
            values.forEach((name, value) -> {
                String key = requireText(name, "An attribute needs a name");
                if (key.length() > MAX_ATTRIBUTE_NAME || Objects.requireNonNull(value, "value").length() > MAX_ATTRIBUTE_VALUE) {
                    throw new IllegalArgumentException("Attribute " + key + " is too long");
                }
                attributes.put(key, value);
            });
        } catch (RuntimeException refused) {
            attributes.clear();
            attributes.putAll(before); // all or nothing
            throw refused;
        }
        if (!attributes.equals(before)) {
            changed();
        }
    }

    /** Removes one of its attributes; nothing happens when it has none by that name. */
    public void removeAttribute(String name) {
        requireActive("change its attributes");
        if (name != null && attributes.remove(name.strip()) != null) {
            changed();
        }
    }

    public void discontinue() {
        requireActive("be discontinued");
        status = Status.DISCONTINUED;
        recordEvent(new ProductEvent.ProductDiscontinued(id(), chartId, DomainClock.now()));
    }

    public void reactivate() {
        if (status == Status.ACTIVE) {
            return;
        }
        status = Status.ACTIVE;
        changed();
    }

    private void changed() {
        recordEvent(new ProductEvent.ProductChanged(id(), chartId, snapshot(), DomainClock.now()));
    }

    // ---------- reading ----------

    /** True when it is kept in stock, with a quantity and a cost. */
    public boolean stocked() {
        return form.stocked();
    }

    /** The supplier to buy it from first: the preferred one, else the first linked. */
    public Optional<Supply> preferredSupplier() {
        return suppliers.stream().filter(Supply::preferred).findFirst().or(() -> suppliers.stream().findFirst());
    }

    public ChartOfAccountsId chartId() { return chartId; }
    public String code() { return code; }
    public String name() { return name; }
    public ProductForm form() { return form; }
    public AccountId incomeAccount() { return incomeAccount; }
    public AccountId cogsAccount() { return cogsAccount; }
    public Optional<BigDecimal> price() { return Optional.ofNullable(price); }
    public Optional<VatRate> vat() { return Optional.ofNullable(vat); }
    public List<Supply> suppliers() { return List.copyOf(suppliers); }
    /** Its attributes, by name, in the order added; not to be changed here (see {@link #setAttribute}). */
    public Map<String, String> attributes() { return Collections.unmodifiableMap(attributes); }
    public Optional<String> attribute(String name) { return Optional.ofNullable(name == null ? null : attributes.get(name.strip())); }
    public Status status() { return status; }

    // ---------- storage ----------

    public record Snapshot(ProductId id, ChartOfAccountsId chartId, String code, String name, ProductForm form,
                           AccountId incomeAccount, AccountId cogsAccount, BigDecimal price, VatRate vat, List<Supply> suppliers,
                           Map<String, String> attributes, Status status, long version) {
        public Snapshot {
            attributes = attributes == null ? Map.of() : Collections.unmodifiableMap(new LinkedHashMap<>(attributes));
        }
    }

    public Snapshot snapshot() {
        return new Snapshot(id(), chartId, code, name, form, incomeAccount, cogsAccount, price, vat, suppliers(), attributes, status,
                            version());
    }

    public static Product restore(Snapshot s) {
        Product p = new Product(s.id(), s.chartId(), s.code(), s.name(), s.form(), s.incomeAccount(), s.cogsAccount(), s.price(),
                                s.vat());
        p.suppliers.addAll(s.suppliers());
        p.attributes.putAll(s.attributes());
        p.status = s.status();
        p.restoreVersion(s.version());
        return p;
    }

    private void requireActive(String what) {
        if (status != Status.ACTIVE) {
            throw new IllegalStateException(name + " is discontinued: it cannot " + what);
        }
    }

    private static String requireText(String text, String message) {
        Objects.requireNonNull(text, message);
        if (text.isBlank()) {
            throw new IllegalArgumentException(message);
        }
        return text.strip();
    }

    private static BigDecimal requirePrice(BigDecimal price) {
        if (price != null && price.signum() < 0) {
            throw new IllegalArgumentException("A price cannot be negative: " + price);
        }
        return price;
    }
}
