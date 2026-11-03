package io.joshuasalcedo.accounting.test;

import io.joshuasalcedo.accounting.application.AccountingPorts;
import io.joshuasalcedo.accounting.domain.EventPublisher;
import io.joshuasalcedo.accounting.domain.core.money.ExchangeRates;
import io.joshuasalcedo.accounting.infrastructure.AccountingStorage;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;
import java.util.Properties;
import java.util.UUID;

/** Fresh databases for tests: H2 in memory by default, or the local PostgreSQL. */
public final class Databases {

    /** Child tables first, so they can be dropped in this order. */
    private static final List<String> TABLES = List.of("reconciliation_item", "reconciliation", "import_rule_share",
            "import_rule_condition", "import_rule_bank_account", "import_rule", "bank_transaction", "bank_account",
            "journal_line", "journal_entry", "account", "chart_currency", "chart_of_accounts");

    private Databases() {
    }

    /** A new, empty H2 database in memory, alive until the JVM ends. */
    public static Properties h2() {
        Properties p = new Properties();
        p.setProperty(AccountingStorage.URL, "jdbc:h2:mem:accounting-" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1");
        p.setProperty(AccountingStorage.USERNAME, "sa");
        p.setProperty(AccountingStorage.PASSWORD, "");
        return p;
    }

    /**
     * The PostgreSQL database named by {@code simulation.url} (default a local one), emptied of
     * the accounting tables first so every run starts clean.
     */
    public static Properties postgres() {
        Properties p = new Properties();
        p.setProperty(AccountingStorage.URL,
                System.getProperty("simulation.url", "jdbc:postgresql://localhost:5432/accounting_simulation"));
        p.setProperty(AccountingStorage.USERNAME, System.getProperty("simulation.username", "dev"));
        p.setProperty(AccountingStorage.PASSWORD, System.getProperty("simulation.password", "development"));
        try (Connection c = DriverManager.getConnection(p.getProperty(AccountingStorage.URL),
                p.getProperty(AccountingStorage.USERNAME), p.getProperty(AccountingStorage.PASSWORD));
             Statement s = c.createStatement()) {
            for (String table : TABLES) {
                s.execute("DROP TABLE IF EXISTS " + table + " CASCADE");
            }
        } catch (SQLException e) {
            throw new IllegalStateException("Cannot reach PostgreSQL at " + p.getProperty(AccountingStorage.URL), e);
        }
        return p;
    }

    /** The database chosen by {@code -Dsimulation.db} (h2 or postgres). */
    public static Properties chosen() {
        return "postgres".equalsIgnoreCase(System.getProperty("simulation.db", "h2")) ? postgres() : h2();
    }

    public static AccountingPorts connect(Properties properties, EventPublisher publisher, ExchangeRates rates) {
        return AccountingStorage.connect(properties, publisher, rates);
    }
}
