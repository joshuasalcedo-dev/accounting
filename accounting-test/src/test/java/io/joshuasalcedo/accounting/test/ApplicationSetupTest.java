package io.joshuasalcedo.accounting.test;

import io.joshuasalcedo.accounting.application.AccountingPorts;
import io.joshuasalcedo.accounting.application.AccountingService;
import io.joshuasalcedo.accounting.application.ReportingService;
import io.joshuasalcedo.accounting.application.dto.BusinessSetup;
import io.joshuasalcedo.accounting.domain.core.account.AccountId;
import io.joshuasalcedo.accounting.domain.core.account.ChartOfAccounts;
import io.joshuasalcedo.accounting.domain.core.account.ChartOfAccountsId;
import io.joshuasalcedo.accounting.domain.core.journal.JournalEntry;
import io.joshuasalcedo.accounting.infrastructure.AccountingStorage;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import javax.sql.DataSource;
import java.io.PrintWriter;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.LocalDate;
import java.util.Set;
import java.util.UUID;
import java.util.logging.Logger;

import static io.joshuasalcedo.accounting.domain.core.money.FiatCurrency.PHP;
import static io.joshuasalcedo.accounting.domain.core.money.FiatCurrency.USD;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * What an application does to use the library: set up its books from configuration, keep the
 * tables in their own schema, and save inside its own transactions.
 */
class ApplicationSetupTest {

    private static final ChartOfAccountsId BOOKS = new ChartOfAccountsId(UUID.fromString("7c1e8a9e-0000-4000-8000-000000000001"));
    private static final AccountId CASH = new AccountId("10200");
    private static final AccountId SALES = new AccountId("40000");
    private static final LocalDate DAY = LocalDate.of(2026, 11, 3);

    private String url;

    @BeforeEach
    void setUp() {
        url = "jdbc:h2:mem:app-" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1";
    }

    @Test
    void settingUpTheBooksIsSafeOnEveryStart() {
        AccountingPorts ports = AccountingStorage.builder().url(url, "sa", "").schema("accounting").connect();
        AccountingService accounting = new AccountingService(ports);
        BusinessSetup setup = new BusinessSetup(BOOKS, PHP, "commission-agency", Set.of());

        ChartOfAccounts first = accounting.setUpBooks(setup);
        accounting.renameAccount(BOOKS, SALES, "Agency commission");
        ChartOfAccounts again = accounting.setUpBooks(new BusinessSetup(BOOKS, PHP, "commission-agency", Set.of(USD)));

        assertThat(first.id()).isEqualTo(BOOKS);
        assertThat(again.find(SALES).orElseThrow().name()).isEqualTo("Agency commission"); // not re-created
        assertThat(again.isEnabled(USD)).isTrue();
        assertThat(again.accounts()).hasSameSizeAs(first.accounts());
        assertThatThrownBy(() -> accounting.setUpBooks(new BusinessSetup(BOOKS, USD, "commission-agency", Set.of())))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("cannot change");
    }

    @Test
    void theTablesLiveInTheirOwnSchema() throws SQLException {
        AccountingPorts ports = AccountingStorage.builder().url(url, "sa", "").schema("accounting").connect();
        new AccountingService(ports).setUpBooks(new BusinessSetup(BOOKS, PHP, "general", Set.of()));

        try (Connection c = DriverManager.getConnection(url, "sa", "");
             Statement s = c.createStatement()) {
            assertThat(count(s, "SELECT COUNT(*) FROM accounting.chart_of_accounts")).isEqualTo(1);
            assertThat(count(s, "SELECT COUNT(*) FROM INFORMATION_SCHEMA.TABLES WHERE TABLE_SCHEMA = 'PUBLIC' "
                    + "AND TABLE_NAME = 'CHART_OF_ACCOUNTS'")).isZero();
        }
        assertThatThrownBy(() -> AccountingStorage.builder().schema("drop table; --"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void insideTheApplicationsTransactionASaleAndItsEntryCommitOrRollBackTogether() throws SQLException {
        AppTransactions app = new AppTransactions(url);
        app.run(c -> c.createStatement().execute("CREATE TABLE sale (id VARCHAR(36) PRIMARY KEY, amount DECIMAL(20,2))"));
        AccountingPorts ports = AccountingStorage.builder()
                .applicationTransactions(app.transactionAwareDataSource(), app::run)
                .schema("accounting")
                .connect();
        AccountingService accounting = new AccountingService(ports);
        ReportingService reporting = new ReportingService(ports);
        accounting.setUpBooks(new BusinessSetup(BOOKS, PHP, "general", Set.of()));

        // the sale is saved and booked in one of the application's transactions
        app.run(c -> {
            c.createStatement().execute("INSERT INTO sale VALUES ('S-1', 500.00)");
            accounting.postEntry(BOOKS, cashSale(reporting, "Sale S-1", "500.00"));
        });
        // this one fails after booking, so both the sale and its entry must be gone
        assertThatThrownBy(() -> app.run(c -> {
            c.createStatement().execute("INSERT INTO sale VALUES ('S-2', 300.00)");
            accounting.postEntry(BOOKS, cashSale(reporting, "Sale S-2", "300.00"));
            throw new IllegalStateException("payment provider down");
        })).hasMessageContaining("payment provider down");

        assertThat(app.query("SELECT COUNT(*) FROM sale")).isEqualTo(1);
        assertThat(reporting.balance(BOOKS, CASH, DAY)).isEqualByComparingTo("500.00");
        assertThat(reporting.verifyBalances(BOOKS).isCorrect()).isTrue();
        assertThat(app.libraryCommitted).as("the library never commits the application's transaction").isFalse();
    }

    // ---- helpers

    private static JournalEntry cashSale(ReportingService reporting, String description, String amount) {
        ChartOfAccounts chart = reporting.chartOfAccounts(BOOKS);
        return JournalEntry.create(chart, DAY, description)
                .debit(chart.find(CASH).orElseThrow(), new BigDecimal(amount))
                .credit(chart.find(SALES).orElseThrow(), new BigDecimal(amount));
    }

    private static long count(Statement s, String sql) throws SQLException {
        try (ResultSet r = s.executeQuery(sql)) {
            r.next();
            return r.getLong(1);
        }
    }

    @FunctionalInterface
    interface SqlWork {
        void apply(Connection connection) throws SQLException;
    }

    /**
     * A stand-in for an application's transaction manager (what Spring does): one connection per
     * transaction, bound to the thread, and a data source that hands that same connection out and
     * ignores close, commit and rollback from anyone but the manager.
     */
    static final class AppTransactions {
        private final String url;
        private final ThreadLocal<Connection> bound = new ThreadLocal<>();
        volatile boolean libraryCommitted;

        AppTransactions(String url) {
            this.url = url;
        }

        void run(Runnable work) {
            run(c -> work.run());
        }

        void run(SqlWork work) {
            if (bound.get() != null) {
                try {
                    work.apply(bound.get());
                } catch (SQLException e) {
                    throw new IllegalStateException(e);
                }
                return;
            }
            try (Connection c = DriverManager.getConnection(url, "sa", "")) {
                c.setAutoCommit(false);
                bound.set(c);
                try {
                    work.apply(c);
                    c.commit();
                } catch (RuntimeException | SQLException e) {
                    c.rollback();
                    throw e instanceof RuntimeException r ? r : new IllegalStateException(e);
                } finally {
                    bound.remove();
                }
            } catch (SQLException e) {
                throw new IllegalStateException(e);
            }
        }

        long query(String sql) throws SQLException {
            try (Connection c = DriverManager.getConnection(url, "sa", ""); Statement s = c.createStatement()) {
                return count(s, sql);
            }
        }

        DataSource transactionAwareDataSource() {
            return new DataSource() {
                @Override
                public Connection getConnection() throws SQLException {
                    Connection real = bound.get();
                    if (real == null) {
                        return DriverManager.getConnection(url, "sa", ""); // outside a transaction, e.g. creating tables
                    }
                    return (Connection) Proxy.newProxyInstance(Connection.class.getClassLoader(), new Class<?>[]{Connection.class},
                            (proxy, method, args) -> switch (method.getName()) {
                                case "close" -> null;
                                case "commit", "rollback", "setAutoCommit" -> {
                                    libraryCommitted = true;
                                    yield null;
                                }
                                default -> {
                                    try {
                                        yield method.invoke(real, args);
                                    } catch (InvocationTargetException e) {
                                        throw e.getCause();
                                    }
                                }
                            });
                }

                @Override public Connection getConnection(String u, String p) throws SQLException { return getConnection(); }
                @Override public PrintWriter getLogWriter() { return null; }
                @Override public void setLogWriter(PrintWriter out) { }
                @Override public void setLoginTimeout(int seconds) { }
                @Override public int getLoginTimeout() { return 0; }
                @Override public Logger getParentLogger() { return Logger.getGlobal(); }
                @Override public <T> T unwrap(Class<T> type) { throw new UnsupportedOperationException(); }
                @Override public boolean isWrapperFor(Class<?> type) { return false; }
            };
        }
    }
}
