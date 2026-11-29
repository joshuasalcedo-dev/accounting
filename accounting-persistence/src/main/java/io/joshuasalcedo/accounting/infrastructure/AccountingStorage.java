package io.joshuasalcedo.accounting.infrastructure;

import io.joshuasalcedo.accounting.application.AccountingPorts;
import io.joshuasalcedo.accounting.application.BusinessPorts;
import io.joshuasalcedo.accounting.application.dto.TaxAccounts;
import io.joshuasalcedo.accounting.application.repository.AuditSink;
import io.joshuasalcedo.accounting.application.repository.ChartTemplateRepository;
import io.joshuasalcedo.accounting.application.repository.UnitOfWork;
import io.joshuasalcedo.accounting.application.template.ResourceChartTemplates;
import io.joshuasalcedo.accounting.domain.EventPublisher;
import io.joshuasalcedo.accounting.domain.core.money.ExchangeRates;
import io.joshuasalcedo.accounting.infrastructure.jdbc.BusinessSchema;
import io.joshuasalcedo.accounting.infrastructure.jdbc.Jdbc;
import io.joshuasalcedo.accounting.infrastructure.jdbc.JdbcBalanceStore;
import io.joshuasalcedo.accounting.infrastructure.jdbc.JdbcBankAccountRepository;
import io.joshuasalcedo.accounting.infrastructure.jdbc.JdbcBankTransactionRepository;
import io.joshuasalcedo.accounting.infrastructure.jdbc.JdbcChartOfAccountsRepository;
import io.joshuasalcedo.accounting.infrastructure.jdbc.JdbcImportRuleRepository;
import io.joshuasalcedo.accounting.infrastructure.jdbc.JdbcJournalEntryRepository;
import io.joshuasalcedo.accounting.infrastructure.jdbc.JdbcReconciliationRepository;
import io.joshuasalcedo.accounting.infrastructure.jdbc.SchemaNames;
import io.joshuasalcedo.accounting.infrastructure.jdbc.SimpleDataSource;

import javax.sql.DataSource;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.io.UncheckedIOException;
import java.lang.System.Logger;
import java.lang.System.Logger.Level;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Objects;
import java.util.Optional;
import java.util.Properties;

/**
 * The built-in storage: the library's own SQL tables and JDBC repositories, ready as
 * {@link AccountingPorts}. It needs no library, only your database's JDBC driver (e.g. PostgreSQL's).
 *
 * <p>Build it with {@link #builder()}:
 * <pre>
 * // on its own, from a JDBC URL or a pool: it runs its own transactions
 * AccountingPorts ports = AccountingStorage.builder()
 *         .dataSource(pool)
 *         .schema("accounting")                    // its tables in their own schema
 *         .publisher(events).rates(rates)
 *         .connect();
 *
 * // inside an application's transactions (e.g. Spring): a sale and its journal entry commit together
 * AccountingPorts ports = AccountingStorage.builder()
 *         .applicationTransactions(new TransactionAwareDataSourceProxy(dataSource),
 *                 work -> transactionTemplate.executeWithoutResult(status -> work.run()))
 *         .schema("accounting")
 *         .connect();
 * </pre>
 *
 * Or with properties ({@link #builder()}{@code .properties(...)}, or {@link #connect(EventPublisher, ExchangeRates)}):
 * <pre>
 * accounting.datasource.url=jdbc:postgresql://localhost:5432/accounting
 * accounting.datasource.username=accounting
 * accounting.datasource.password=secret
 * accounting.schema.name=accounting  # the tables' schema; empty for the connection's default
 * accounting.schema.create=true      # create the tables if missing; the default
 * accounting.audit=log               # every change to the audit logger at DEBUG (the default), or none
 * </pre>
 * {@link #loadProperties()} reads them from the file named by the system property
 * {@code accounting.config}, else {@code accounting.properties} in the working directory, else
 * {@code accounting.properties} on the class path; a system property with the same name overrides
 * any of them, so a password can come from {@code -Daccounting.datasource.password=...}.
 *
 * <p>The tables are {@code db/schema.sql} in this library: standard SQL for PostgreSQL that also
 * runs on H2.
 */
public final class AccountingStorage {

    public static final String URL = "accounting.datasource.url";
    public static final String USERNAME = "accounting.datasource.username";
    public static final String PASSWORD = "accounting.datasource.password";
    /** The schema the tables are in; empty or unset for the connection's default. */
    public static final String SCHEMA_NAME = "accounting.schema.name";
    public static final String CREATE_SCHEMA = "accounting.schema.create";
    public static final String CONFIG_FILE = "accounting.config";
    /** Where every committed change goes for an audit trail: {@code log} (the default) or {@code none}. */
    public static final String AUDIT = "accounting.audit";
    public static final String DEFAULT_FILE = "accounting.properties";
    private static final String SCHEMA = "/db/schema.sql";

    private static final Logger LOG = System.getLogger("io.joshuasalcedo.accounting");

    private AccountingStorage() {
    }

    public static Builder builder() {
        return new Builder();
    }

    /** Connects using {@link #loadProperties()}. */
    public static AccountingPorts connect(EventPublisher publisher, ExchangeRates rates) {
        return connect(loadProperties(), publisher, rates);
    }

    /** Connects using {@link #loadProperties()}, sending every change to {@code audit}. */
    public static AccountingPorts connect(EventPublisher publisher, ExchangeRates rates, AuditSink audit) {
        return connect(loadProperties(), publisher, rates, audit);
    }

    /** Connects using the {@code accounting.*} properties in {@code properties}. */
    public static AccountingPorts connect(Properties properties, EventPublisher publisher, ExchangeRates rates) {
        return builder().properties(properties).publisher(publisher).rates(rates).connect();
    }

    /** Connects using the {@code accounting.*} properties, sending every change to {@code audit}. */
    public static AccountingPorts connect(Properties properties, EventPublisher publisher, ExchangeRates rates,
                                         AuditSink audit) {
        return builder().properties(properties).publisher(publisher).rates(rates).audit(audit).connect();
    }

    /**
     * Connects to {@code dataSource}, e.g. your application's connection pool, running its own
     * transactions, with the tables in the connection's default schema.
     *
     * @param createSchema whether to create the tables that are missing
     */
    public static AccountingPorts connect(DataSource dataSource, boolean createSchema, EventPublisher publisher,
                                          ExchangeRates rates) {
        return builder().dataSource(dataSource).createSchema(createSchema).publisher(publisher).rates(rates).connect();
    }

    /** As {@link #connect(DataSource, boolean, EventPublisher, ExchangeRates)}, sending every change to {@code audit}. */
    public static AccountingPorts connect(DataSource dataSource, boolean createSchema, EventPublisher publisher,
                                          ExchangeRates rates, AuditSink audit) {
        return builder().dataSource(dataSource).createSchema(createSchema).publisher(publisher).rates(rates)
                .audit(audit).connect();
    }

    /** Creates the tables and indexes that do not exist yet, in the default schema. Safe to run every start-up. */
    public static void createSchema(DataSource dataSource) {
        createSchema(dataSource, null);
    }

    /**
     * Creates {@code schema} and the tables and indexes in it that do not exist yet. Safe to run
     * every start-up.
     *
     * @param schema the schema name, or null for the connection's default schema
     */
    public static void createSchema(DataSource dataSource, String schema) {
        SchemaNames names = SchemaNames.of(schema);
        String script = readResource(SCHEMA) + "\n;\n" + readResource(BusinessSchema.SCRIPT);
        int statements = 0;
        try (Connection connection = dataSource.getConnection(); Statement statement = connection.createStatement()) {
            if (!connection.getAutoCommit()) {
                connection.setAutoCommit(true); // a pool may hand out connections that never commit on their own
            }
            if (!names.isDefault()) {
                statement.execute("CREATE SCHEMA IF NOT EXISTS " + names.name());
            }
            for (String sql : script.replaceAll("(?m)^\\s*--.*$", "").split(";")) {
                if (!sql.isBlank()) {
                    statement.execute(names.apply(sql.strip()));
                    statements++;
                }
            }
        } catch (SQLException e) {
            throw new AccountingStorageException("Creating the accounting tables failed", e);
        }
        LOG.log(Level.DEBUG, "Accounting tables checked in {0} ({1} statements)", names, statements);
    }

    /** Builds {@link AccountingPorts} on the built-in storage. Only a data source (or URL) is required. */
    public static final class Builder {

        private DataSource dataSource;
        private TaxAccounts taxes = TaxAccounts.none();
        private UnitOfWork applicationTransactions;
        private String url;
        private String username;
        private String password;
        private String schema;
        private boolean createSchema = true;
        private EventPublisher publisher = event -> { };
        private ExchangeRates rates = (from, to, date) -> Optional.empty();
        private AuditSink audit = AuditSink.log();
        private ChartTemplateRepository templates;

        private Builder() {
        }

        /** The {@code accounting.*} settings in {@code properties}; system properties win over them. */
        public Builder properties(Properties properties) {
            Objects.requireNonNull(properties, "properties");
            String configuredUrl = setting(properties, URL);
            if (configuredUrl != null && !configuredUrl.isBlank()) {
                url(configuredUrl, setting(properties, USERNAME), setting(properties, PASSWORD));
            }
            String configuredSchema = setting(properties, SCHEMA_NAME);
            if (configuredSchema != null) {
                schema(configuredSchema);
            }
            if (setting(properties, CREATE_SCHEMA) != null) {
                createSchema(!"false".equalsIgnoreCase(setting(properties, CREATE_SCHEMA).strip()));
            }
            if (setting(properties, AUDIT) != null) {
                audit(auditFrom(properties));
            }
            return this;
        }

        /** Connects with a JDBC URL, one connection at a time; prefer {@link #dataSource} with a pool in production. */
        public Builder url(String url, String username, String password) {
            this.url = Objects.requireNonNull(url, "url");
            this.username = username;
            this.password = password;
            this.dataSource = null;
            this.applicationTransactions = null;
            return this;
        }

        /** Connects with {@code dataSource}, e.g. a connection pool; the library runs its own transactions. */
        public Builder dataSource(DataSource dataSource) {
            this.dataSource = Objects.requireNonNull(dataSource, "dataSource");
            this.applicationTransactions = null;
            this.url = null;
            return this;
        }

        /**
         * Works inside the application's transactions, so the library's saves and the
         * application's own commit or roll back together.
         *
         * @param transactionAware a data source that hands out the current transaction's
         *                         connection, e.g. Spring's {@code TransactionAwareDataSourceProxy}
         * @param transactions     runs one unit of work in one of the application's transactions,
         *                         e.g. {@code work -> transactionTemplate.executeWithoutResult(s -> work.run())}
         */
        public Builder applicationTransactions(DataSource transactionAware, UnitOfWork transactions) {
            this.dataSource = Objects.requireNonNull(transactionAware, "transactionAware");
            this.applicationTransactions = Objects.requireNonNull(transactions, "transactions");
            this.url = null;
            return this;
        }

        /** Puts the tables in {@code schema}, e.g. "accounting"; null or blank for the connection's default. */
        public Builder schema(String schema) {
            SchemaNames.of(schema); // checks the name now, not at the first query
            this.schema = schema;
            return this;
        }

        /** Whether to create the schema and the missing tables when connecting; the default is true. */
        public Builder createSchema(boolean createSchema) {
            this.createSchema = createSchema;
            return this;
        }

        /** Receives every event after its change is committed; the default does nothing. */
        public Builder publisher(EventPublisher publisher) {
            this.publisher = Objects.requireNonNull(publisher, "publisher");
            return this;
        }

        /** Exchange rates, for foreign-currency accounts; the default knows none. */
        public Builder rates(ExchangeRates rates) {
            this.rates = Objects.requireNonNull(rates, "rates");
            return this;
        }

        /** Receives every committed change for an audit trail; the default is {@link AuditSink#log()}. */
        public Builder audit(AuditSink audit) {
            this.audit = Objects.requireNonNull(audit, "audit");
            return this;
        }

        /** The starter charts; the default is the built-in ones, {@link ResourceChartTemplates}. */
        public Builder templates(ChartTemplateRepository templates) {
            this.templates = Objects.requireNonNull(templates, "templates");
            return this;
        }

        /** Where VAT on bills and invoices is kept; without it, a bill or invoice with VAT is refused. */
        public Builder taxes(TaxAccounts taxes) {
            this.taxes = Objects.requireNonNull(taxes, "taxes");
            return this;
        }

        /** Creates the tables if asked, and returns the ports to build the books' services with. */
        public AccountingPorts connect() {
            return open().accounting();
        }

        /**
         * Creates the tables if asked, and returns both: the books' ports and the business side's (contacts, catalog,
         * bills, invoices, payments), kept in the same database and the same transactions.
         */
        public Storage open() {
            DataSource source = dataSource;
            if (source == null) {
                if (url == null || url.isBlank()) {
                    throw new IllegalStateException("Give a data source, or set " + URL + " to the JDBC URL of the accounting database");
                }
                source = new SimpleDataSource(url, username, password);
                LOG.log(Level.INFO, "Accounting storage at {0}", withoutSecrets(url));
            }
            SchemaNames names = SchemaNames.of(schema);
            if (createSchema) {
                AccountingStorage.createSchema(source, schema);
            }
            boolean managed = applicationTransactions != null;
            Jdbc jdbc = managed ? Jdbc.managed(source, names) : Jdbc.standalone(source, names);
            UnitOfWork unitOfWork = managed ? applicationTransactions : jdbc;
            LOG.log(Level.DEBUG, "Accounting storage ready: tables in {0}, {1} transactions", names,
                    managed ? "the application's" : "its own");
            AccountingPorts accounting = new AccountingPorts(new JdbcChartOfAccountsRepository(jdbc),
                    templates != null ? templates : new ResourceChartTemplates(),
                    new JdbcJournalEntryRepository(jdbc), new JdbcBankAccountRepository(jdbc),
                    new JdbcBankTransactionRepository(jdbc), new JdbcImportRuleRepository(jdbc),
                    new JdbcReconciliationRepository(jdbc), publisher, rates, unitOfWork, new JdbcBalanceStore(jdbc), audit);
            return new Storage(accounting, BusinessSchema.ports(jdbc, taxes));
        }
    }

    /** The books' ports and the business side's, on one database. */
    public record Storage(AccountingPorts accounting, BusinessPorts business) {
        public Storage {
            Objects.requireNonNull(accounting, "accounting");
            Objects.requireNonNull(business, "business");
        }
    }

    /** The {@code accounting.*} settings from the usual places; see the class description. */
    public static Properties loadProperties() {
        Properties properties = new Properties();
        String file = System.getProperty(CONFIG_FILE);
        Path path = file != null ? Path.of(file) : Path.of(DEFAULT_FILE);
        try {
            if (Files.exists(path)) {
                try (Reader reader = Files.newBufferedReader(path, StandardCharsets.UTF_8)) {
                    properties.load(reader);
                }
                LOG.log(Level.DEBUG, "Accounting settings from {0}", path.toAbsolutePath());
            } else if (file != null) {
                throw new IllegalArgumentException(CONFIG_FILE + " points to " + path + ", which does not exist");
            } else {
                ClassLoader loader = Thread.currentThread().getContextClassLoader();
                InputStream in = loader == null ? null : loader.getResourceAsStream(DEFAULT_FILE);
                if (in != null) {
                    try (Reader reader = new InputStreamReader(in, StandardCharsets.UTF_8)) {
                        properties.load(reader);
                    }
                    LOG.log(Level.DEBUG, "Accounting settings from the class path");
                }
            }
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot read the accounting settings", e);
        }
        return properties;
    }

    // ---- helpers

    /** The audit sink the {@value #AUDIT} setting names. */
    private static AuditSink auditFrom(Properties properties) {
        String value = String.valueOf(setting(properties, AUDIT)).strip().toLowerCase(java.util.Locale.ROOT);
        return switch (value) {
            case "none", "off", "false" -> AuditSink.none();
            case "log", "null", "" -> AuditSink.log();
            default -> throw new IllegalArgumentException(AUDIT + " must be log or none, not " + value);
        };
    }

    /** A system property wins over the file, so secrets can stay out of it. */
    private static String setting(Properties properties, String name) {
        return System.getProperty(name, properties.getProperty(name));
    }

    /** The URL without anything after "?" or ";", where drivers allow passwords. */
    private static String withoutSecrets(String url) {
        int cut = url.length();
        for (char c : new char[]{'?', ';'}) {
            int at = url.indexOf(c);
            if (at >= 0) {
                cut = Math.min(cut, at);
            }
        }
        return url.substring(0, cut);
    }

    private static String readResource(String name) {
        try (InputStream in = AccountingStorage.class.getResourceAsStream(name)) {
            if (in == null) {
                throw new IllegalStateException("Missing resource " + name);
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot read " + name, e);
        }
    }
}
