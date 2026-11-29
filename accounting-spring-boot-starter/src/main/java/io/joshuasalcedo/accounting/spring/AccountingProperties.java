package io.joshuasalcedo.accounting.spring;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.LinkedHashSet;
import java.util.Set;
import java.util.UUID;

/**
 * The books' configuration, under {@code accounting.*}:
 * <pre>
 * accounting.schema.name=accounting                  # the tables' schema; empty for the connection's default
 * accounting.schema.create=true                      # create missing tables on start (default)
 * accounting.audit=log                               # every change to the audit logger (default), or none
 * accounting.business.chart-id=7c1e8a9e-...          # set to set up the books on start; fixed, so every start finds them
 * accounting.business.currency=PHP                   # the base currency; can never change
 * accounting.business.industry=commission-agency     # the starter chart (a folder in templates/accounts)
 * accounting.business.currencies=USD                 # other currencies to enable
 * accounting.tenancy=none                            # or schema: many tenants' books, each in a schema of its own
 * accounting.tenant-schema-prefix=tenant_            # with tenancy=schema: what a tenant's schema is called before its id
 * </pre>
 */
@ConfigurationProperties("accounting")
public class AccountingProperties {

    private final Schema schema = new Schema();
    private final Business business = new Business();
    /** Where every change is audited: {@code log} (the audit logger, at DEBUG) or {@code none}. */
    private String audit = "log";
    /**
     * Whose books: {@code none} (one business's books, the default) or {@code schema} (many tenants' books in the
     * application's database, each in a schema of its own, through {@code AccountingTenants}).
     */
    private String tenancy = "none";
    /** With {@code tenancy=schema}: what a tenant's schema is called before its id. */
    private String tenantSchemaPrefix = "tenant_";

    public String getTenancy() {
        return tenancy;
    }

    public void setTenancy(String tenancy) {
        this.tenancy = tenancy;
    }

    public String getTenantSchemaPrefix() {
        return tenantSchemaPrefix;
    }

    public void setTenantSchemaPrefix(String tenantSchemaPrefix) {
        this.tenantSchemaPrefix = tenantSchemaPrefix;
    }

    public Schema getSchema() {
        return schema;
    }

    public Business getBusiness() {
        return business;
    }

    public String getAudit() {
        return audit;
    }

    public void setAudit(String audit) {
        this.audit = audit;
    }

    /** Where the tables are. */
    public static class Schema {
        /** The tables' schema, e.g. "accounting"; empty for the connection's default. */
        private String name;
        /** Whether to create the schema and any missing tables on start. */
        private boolean create = true;

        public String getName() {
            return name;
        }

        public void setName(String name) {
            this.name = name;
        }

        public boolean isCreate() {
            return create;
        }

        public void setCreate(boolean create) {
            this.create = create;
        }
    }

    /** The business whose books are set up on start, when its chart id is set. */
    public static class Business {
        /** The books' id: the same on every start. Unset: the books are not set up on start. */
        private UUID chartId;
        /** The base currency, e.g. PHP; can never change once the books exist. */
        private String currency;
        /** The starter chart to create them from, e.g. "commission-agency". */
        private String industry = "general";
        /** Other currencies to enable, e.g. USD. */
        private Set<String> currencies = new LinkedHashSet<>();

        /** The account input VAT (VAT on what is bought) is kept on, e.g. 12300; none when blank. */
        private String inputVatAccount;

        /** The account output VAT (VAT on what is sold) is kept on, e.g. 22200; none when blank. */
        private String outputVatAccount;

        public String getInputVatAccount() {
            return inputVatAccount;
        }

        public void setInputVatAccount(String inputVatAccount) {
            this.inputVatAccount = inputVatAccount;
        }

        public String getOutputVatAccount() {
            return outputVatAccount;
        }

        public void setOutputVatAccount(String outputVatAccount) {
            this.outputVatAccount = outputVatAccount;
        }

        public UUID getChartId() {
            return chartId;
        }

        public void setChartId(UUID chartId) {
            this.chartId = chartId;
        }

        public String getCurrency() {
            return currency;
        }

        public void setCurrency(String currency) {
            this.currency = currency;
        }

        public String getIndustry() {
            return industry;
        }

        public void setIndustry(String industry) {
            this.industry = industry;
        }

        public Set<String> getCurrencies() {
            return currencies;
        }

        public void setCurrencies(Set<String> currencies) {
            this.currencies = currencies;
        }
    }
}
