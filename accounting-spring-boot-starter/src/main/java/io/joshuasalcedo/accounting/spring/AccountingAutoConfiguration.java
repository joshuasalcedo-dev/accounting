package io.joshuasalcedo.accounting.spring;

import io.joshuasalcedo.accounting.application.AccountingPorts;
import io.joshuasalcedo.accounting.application.AccountingService;
import io.joshuasalcedo.accounting.application.BillService;
import io.joshuasalcedo.accounting.application.BusinessPorts;
import io.joshuasalcedo.accounting.application.CatalogService;
import io.joshuasalcedo.accounting.application.ContactService;
import io.joshuasalcedo.accounting.application.InvoiceService;
import io.joshuasalcedo.accounting.application.SettlementService;
import io.joshuasalcedo.accounting.application.dto.TaxAccounts;
import io.joshuasalcedo.accounting.domain.core.account.AccountId;
import io.joshuasalcedo.accounting.application.ReportingService;
import io.joshuasalcedo.accounting.application.dto.BusinessSetup;
import io.joshuasalcedo.accounting.application.repository.AuditSink;
import io.joshuasalcedo.accounting.domain.core.account.ChartOfAccountsId;
import io.joshuasalcedo.accounting.domain.core.money.Currency;
import io.joshuasalcedo.accounting.domain.core.money.ExchangeRates;
import io.joshuasalcedo.accounting.domain.core.money.FiatCurrency;
import io.joshuasalcedo.accounting.infrastructure.AccountingStorage;
import io.joshuasalcedo.accounting.infrastructure.AccountingTenants;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Bean;
import org.springframework.jdbc.datasource.TransactionAwareDataSourceProxy;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import javax.sql.DataSource;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * The books in a Spring Boot application, on its own {@link DataSource} and inside its transactions:
 * <ul>
 *   <li>{@link AccountingPorts}: the library's storage, joining the application's transactions (a change made inside
 *       one commits or rolls back with it), tables created on start unless {@code accounting.schema.create=false}</li>
 *   <li>{@link AccountingService} (every change) and {@link ReportingService} (every read)</li>
 *   <li>{@link BusinessPorts} (contacts, catalog, bills, invoices and their payments, in the same database and
 *       transactions) and the services on them: {@link ContactService}, {@link CatalogService}, {@link BillService},
 *       {@link InvoiceService}, {@link SettlementService}; VAT on the accounts
 *       {@code accounting.business.input-vat-account} and {@code output-vat-account}</li>
 *   <li>the library's events as Spring application events, after the change commits ({@code @EventListener})</li>
 *   <li>an {@link ExchangeRates} or {@link AuditSink} bean of the application's, when it has one</li>
 *   <li>the books set up on start, when {@code accounting.business.chart-id} is set</li>
 * </ul>
 * With {@code accounting.tenancy=schema}, the books of many tenants instead: {@link AccountingTenants} (each tenant
 * in a schema of its own, on the same data source and transactions), and the events as {@link AccountingTenantEvent}s
 * that say whose books changed.
 * Any of these beans the application declares itself is used instead.
 */
@AutoConfiguration(afterName = {
        "org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration",
        "org.springframework.boot.jdbc.autoconfigure.DataSourceTransactionManagerAutoConfiguration",
        "org.springframework.boot.transaction.autoconfigure.TransactionAutoConfiguration"})
@ConditionalOnBean({DataSource.class, PlatformTransactionManager.class})
@EnableConfigurationProperties(AccountingProperties.class)
public class AccountingAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean
    @ConditionalOnProperty(name = "accounting.tenancy", havingValue = "none", matchIfMissing = true)
    AccountingStorage.Storage accountingStorage(DataSource dataSource, PlatformTransactionManager transactionManager,
                                                AccountingProperties properties, ApplicationEventPublisher events,
                                                ObjectProvider<ExchangeRates> rates, ObjectProvider<AuditSink> audit) {
        AccountingStorage.Builder storage = storage(dataSource, transactionManager, properties, rates, audit)
                .publisher(events::publishEvent);
        String schema = properties.getSchema().getName();
        if (schema != null && !schema.isBlank()) {
            storage.schema(schema.strip());
        }
        return storage.open();
    }

    @Bean
    @ConditionalOnMissingBean
    @ConditionalOnBean(AccountingStorage.Storage.class)
    AccountingPorts accountingPorts(AccountingStorage.Storage storage) {
        return storage.accounting();
    }

    @Bean
    @ConditionalOnMissingBean
    @ConditionalOnBean(AccountingStorage.Storage.class)
    BusinessPorts businessPorts(AccountingStorage.Storage storage) {
        return storage.business();
    }

    @Bean
    @ConditionalOnMissingBean
    @ConditionalOnBean({AccountingPorts.class, BusinessPorts.class})
    ContactService contactService(AccountingPorts ports, BusinessPorts business, AccountingService accounting) {
        return new ContactService(ports, business, accounting);
    }

    @Bean
    @ConditionalOnMissingBean
    @ConditionalOnBean({AccountingPorts.class, BusinessPorts.class})
    CatalogService catalogService(AccountingPorts ports, BusinessPorts business, AccountingService accounting) {
        return new CatalogService(ports, business, accounting);
    }

    @Bean
    @ConditionalOnMissingBean
    @ConditionalOnBean({AccountingPorts.class, BusinessPorts.class})
    BillService billService(AccountingPorts ports, BusinessPorts business, AccountingService accounting) {
        return new BillService(ports, business, accounting);
    }

    @Bean
    @ConditionalOnMissingBean
    @ConditionalOnBean({AccountingPorts.class, BusinessPorts.class})
    InvoiceService invoiceService(AccountingPorts ports, BusinessPorts business, AccountingService accounting) {
        return new InvoiceService(ports, business, accounting);
    }

    @Bean
    @ConditionalOnMissingBean
    @ConditionalOnBean({AccountingPorts.class, BusinessPorts.class})
    SettlementService settlementService(AccountingPorts ports, BusinessPorts business, AccountingService accounting) {
        return new SettlementService(ports, business, accounting);
    }

    /** Many tenants' books, each in a schema of its own, on the application's data source and in its transactions. */
    @Bean(destroyMethod = "close")
    @ConditionalOnMissingBean
    @ConditionalOnProperty(name = "accounting.tenancy", havingValue = "schema")
    AccountingTenants accountingTenants(DataSource dataSource, PlatformTransactionManager transactionManager,
                                        AccountingProperties properties, ApplicationEventPublisher events,
                                        ObjectProvider<ExchangeRates> rates, ObjectProvider<AuditSink> audit) {
        return AccountingTenants.builder()
                .storage(() -> storage(dataSource, transactionManager, properties, rates, audit))
                .schemaPrefix(properties.getTenantSchemaPrefix())
                .publisher(tenant -> event -> events.publishEvent(new AccountingTenantEvent(tenant, event)))
                .build();
    }

    /** Storage on the application's data source and in its transactions; everything but the schema and publisher. */
    private static AccountingStorage.Builder storage(DataSource dataSource, PlatformTransactionManager transactionManager,
                                                     AccountingProperties properties, ObjectProvider<ExchangeRates> rates,
                                                     ObjectProvider<AuditSink> audit) {
        if (!properties.getTenancy().equals("none") && !properties.getTenancy().equals("schema")) {
            throw new IllegalStateException("accounting.tenancy is none or schema, not " + properties.getTenancy());
        }
        AccountingStorage.Builder storage = AccountingStorage.builder()
                .applicationTransactions(new TransactionAwareDataSourceProxy(dataSource),
                                         new SpringUnitOfWork(new TransactionTemplate(transactionManager)))
                .createSchema(properties.getSchema().isCreate())
                .taxes(taxes(properties.getBusiness()))
                .audit(audit.getIfAvailable(() -> auditSink(properties.getAudit())));
        rates.ifAvailable(storage::rates);
        return storage;
    }

    @Bean
    @ConditionalOnMissingBean
    @ConditionalOnProperty(name = "accounting.tenancy", havingValue = "none", matchIfMissing = true)
    AccountingService accountingService(AccountingPorts ports) {
        return new AccountingService(ports);
    }

    @Bean
    @ConditionalOnMissingBean
    @ConditionalOnProperty(name = "accounting.tenancy", havingValue = "none", matchIfMissing = true)
    ReportingService reportingService(AccountingPorts ports) {
        return new ReportingService(ports);
    }

    /**
     * Sets up the configured business's books on start: created the first time, newly configured currencies enabled
     * afterwards ({@link AccountingService#setUpBooks}, safe on every start).
     */
    @Bean
    @ConditionalOnProperty(prefix = "accounting.business", name = "chart-id")
    @org.springframework.boot.autoconfigure.condition.ConditionalOnBean(AccountingService.class)
    ApplicationRunner accountingBooksSetUp(AccountingService accounting, AccountingProperties properties) {
        BusinessSetup setup = businessSetup(properties.getBusiness());
        return args -> accounting.setUpBooks(setup);
    }

    static BusinessSetup businessSetup(AccountingProperties.Business b) {
        if (b.getCurrency() == null || b.getCurrency().isBlank()) {
            throw new IllegalStateException("accounting.business.currency is needed to set up the books (e.g. PHP)");
        }
        Set<Currency> others = b.getCurrencies().stream().filter(c -> !c.isBlank())
                .map(c -> (Currency) FiatCurrency.fromCode(c.strip().toUpperCase(Locale.ROOT)))
                .collect(Collectors.toCollection(java.util.LinkedHashSet::new));
        return new BusinessSetup(new ChartOfAccountsId(b.getChartId()), FiatCurrency.fromCode(b.getCurrency().strip().toUpperCase(Locale.ROOT)),
                                 b.getIndustry(), others);
    }

    static TaxAccounts taxes(AccountingProperties.Business b) {
        boolean input = b.getInputVatAccount() != null && !b.getInputVatAccount().isBlank();
        boolean output = b.getOutputVatAccount() != null && !b.getOutputVatAccount().isBlank();
        if (!input && !output) {
            return TaxAccounts.none();
        }
        return new TaxAccounts(input ? new AccountId(b.getInputVatAccount().strip()) : null,
                               output ? new AccountId(b.getOutputVatAccount().strip()) : null);
    }

    static AuditSink auditSink(String audit) {
        return switch (audit == null ? "log" : audit.strip().toLowerCase(Locale.ROOT)) {
            case "log", "" -> AuditSink.log();
            case "none" -> AuditSink.none();
            default -> throw new IllegalStateException("accounting.audit is log or none, not " + audit);
        };
    }
}
