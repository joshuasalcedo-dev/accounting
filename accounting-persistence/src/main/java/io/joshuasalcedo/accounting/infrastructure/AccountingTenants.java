package io.joshuasalcedo.accounting.infrastructure;

import io.joshuasalcedo.accounting.application.AccountingPorts;
import io.joshuasalcedo.accounting.application.BusinessPorts;
import io.joshuasalcedo.accounting.application.AccountingService;
import io.joshuasalcedo.accounting.application.ReportingService;
import io.joshuasalcedo.accounting.domain.EventPublisher;
import io.joshuasalcedo.accounting.domain.TenantId;

import java.util.List;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * The books of many tenants in one database, each in a schema of its own ({@code tenant_acme}): created, with its
 * tables, the first time the tenant's books are used, and kept apart from every other tenant's by the database
 * itself. One storage, services and event publisher per tenant, made once and kept.
 *
 * <pre>{@code
 * AccountingTenants tenants = AccountingTenants.builder()
 *         .storage(() -> AccountingStorage.builder().dataSource(pool))   // everything but the schema
 *         .publisher(tenant -> event -> events.publish(tenant, event))    // optional: which tenant's books changed
 *         .build();
 *
 * tenants.accounting(TenantId.of("acme")).setUpBooks(setup);
 * tenants.reporting(TenantId.of("acme")).chartOfAccounts(chartId);
 * }</pre>
 */
public final class AccountingTenants implements AutoCloseable {

    /**
     * One tenant's books: where they are kept, and the services that change and read them. {@code business} is where
     * its contacts, catalog, bills and invoices are kept, for the business services the application builds on it.
     */
    public record Books(TenantId tenant, String schema, AccountingPorts ports, BusinessPorts business,
                        AccountingService accounting, ReportingService reporting) {
    }

    private final Supplier<AccountingStorage.Builder> storage;
    private final String schemaPrefix;
    private final Function<TenantId, EventPublisher> publisher;
    private final ConcurrentMap<TenantId, Books> books = new ConcurrentHashMap<>();

    private AccountingTenants(Supplier<AccountingStorage.Builder> storage, String schemaPrefix,
                              Function<TenantId, EventPublisher> publisher) {
        this.storage = storage;
        this.schemaPrefix = schemaPrefix;
        this.publisher = publisher;
    }

    public static Builder builder() {
        return new Builder();
    }

    /** The tenant's books: connected (its schema and tables created when missing) the first time, then kept. */
    public Books books(TenantId tenant) {
        Objects.requireNonNull(tenant, "tenant");
        return books.computeIfAbsent(tenant, this::connect);
    }

    /** What changes the tenant's books. */
    public AccountingService accounting(TenantId tenant) {
        return books(tenant).accounting();
    }

    /** What reads the tenant's books. */
    public ReportingService reporting(TenantId tenant) {
        return books(tenant).reporting();
    }

    /** The tenant's storage, for an application that makes its own services. */
    public AccountingPorts ports(TenantId tenant) {
        return books(tenant).ports();
    }

    /** The schema a tenant's books are kept in. */
    public String schemaOf(TenantId tenant) {
        return schemaPrefix + Objects.requireNonNull(tenant, "tenant").value();
    }

    /** The tenants whose books were used since this started. */
    public List<TenantId> connected() {
        return List.copyOf(books.keySet());
    }

    private Books connect(TenantId tenant) {
        String schema = schemaOf(tenant);
        AccountingStorage.Builder builder = Objects.requireNonNull(storage.get(), "the storage supplier gave nothing").schema(schema);
        if (publisher != null) {
            builder.publisher(Objects.requireNonNull(publisher.apply(tenant), "no publisher for " + tenant));
        }
        AccountingStorage.Storage storage = builder.open();
        AccountingPorts ports = storage.accounting();
        return new Books(tenant, schema, ports, storage.business(), new AccountingService(ports), new ReportingService(ports));
    }

    /** Stops every tenant's services. */
    @Override
    public void close() {
        books.values().forEach(b -> b.accounting().close());
        books.clear();
    }

    public static final class Builder {
        private Supplier<AccountingStorage.Builder> storage;
        private String schemaPrefix = "tenant_";
        private Function<TenantId, EventPublisher> publisher;

        private Builder() {
        }

        /**
         * A new storage builder for each tenant, set up with everything but the schema: the data source (or the
         * application's transactions), exchange rates, audit. The schema is set per tenant.
         */
        public Builder storage(Supplier<AccountingStorage.Builder> storage) {
            this.storage = Objects.requireNonNull(storage, "storage");
            return this;
        }

        /** What a tenant's schema is called before its id; the default is {@code tenant_}. */
        public Builder schemaPrefix(String schemaPrefix) {
            this.schemaPrefix = Objects.requireNonNull(schemaPrefix, "schemaPrefix");
            return this;
        }

        /** Each tenant's event publisher, so whoever receives an event knows whose books changed. */
        public Builder publisher(Function<TenantId, EventPublisher> publisher) {
            this.publisher = Objects.requireNonNull(publisher, "publisher");
            return this;
        }

        public AccountingTenants build() {
            if (storage == null) {
                throw new IllegalStateException("give the storage: storage(() -> AccountingStorage.builder().dataSource(...))");
            }
            if (!schemaPrefix.isEmpty() && !schemaPrefix.matches("[A-Za-z_][A-Za-z0-9_]{0,22}")) {
                throw new IllegalArgumentException("a schema prefix is a plain SQL name of at most 23 characters: " + schemaPrefix);
            }
            return new AccountingTenants(storage, schemaPrefix, publisher);
        }
    }
}
