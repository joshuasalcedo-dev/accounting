package io.joshuasalcedo.accounting.infrastructure.jdbc;

import io.joshuasalcedo.accounting.application.repository.UnitOfWork;
import io.joshuasalcedo.accounting.infrastructure.AccountingStorageException;

import javax.sql.DataSource;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.Date;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.sql.Types;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * The connection handling every JDBC repository shares. It works one of two ways:
 *
 * <ul>
 *   <li><b>On its own</b> (the default): it is also the {@link UnitOfWork}. Inside
 *       {@link #inTransaction} every repository uses the same connection, and it commits or rolls
 *       back; outside it, a read takes its own connection and a save runs in its own transaction.</li>
 *   <li><b>Inside the application's transactions</b> ({@link #managed}): the application runs the
 *       transactions (e.g. Spring's), and gives a data source whose connections are the current
 *       transaction's, such as Spring's {@code TransactionAwareDataSourceProxy}. The library then
 *       never commits, rolls back or changes auto-commit; its saves and the application's own
 *       commit or roll back together.</li>
 * </ul>
 *
 * Either way, the tables can sit in a named schema; see {@link SchemaNames}.
 */
public final class Jdbc implements UnitOfWork {

    private final DataSource dataSource;
    private final SchemaNames schema;
    private final boolean managed;
    private final ThreadLocal<Connection> current = new ThreadLocal<>();
    private final ThreadLocal<List<Runnable>> afterCommit = new ThreadLocal<>();

    private Jdbc(DataSource dataSource, SchemaNames schema, boolean managed) {
        this.dataSource = Objects.requireNonNull(dataSource, "dataSource");
        this.schema = Objects.requireNonNull(schema, "schema");
        this.managed = managed;
    }

    /** Runs its own transactions on {@code dataSource}, with the tables in the default schema. */
    public Jdbc(DataSource dataSource) {
        this(dataSource, SchemaNames.of(null), false);
    }

    /** Runs its own transactions on {@code dataSource}, with the tables in {@code schema}. */
    public static Jdbc standalone(DataSource dataSource, SchemaNames schema) {
        return new Jdbc(dataSource, schema, false);
    }

    /**
     * Works inside the application's transactions: {@code transactionAware} must hand out the
     * current transaction's connection, and the application's own {@code UnitOfWork} runs them.
     */
    public static Jdbc managed(DataSource transactionAware, SchemaNames schema) {
        return new Jdbc(transactionAware, schema, true);
    }

    public SchemaNames schema() {
        return schema;
    }

    public boolean isManaged() {
        return managed;
    }

    @FunctionalInterface
    public interface Work<T> {
        T apply(Connection connection) throws SQLException;
    }

    @FunctionalInterface
    public interface Rows<T> {
        T map(ResultSet row) throws SQLException;
    }

    /** A null of a known SQL type; some drivers need the type to bind a null. */
    public record Null(int sqlType) {
    }

    @Override
    public void inTransaction(Runnable work) {
        if (managed) {
            throw new IllegalStateException("The application runs the transactions; use its UnitOfWork, not this one");
        }
        if (current.get() != null) {
            work.run(); // joins the transaction already running
            return;
        }
        try (Connection connection = dataSource.getConnection()) {
            boolean autoCommit = connection.getAutoCommit();
            connection.setAutoCommit(false);
            current.set(schema.wrap(connection));
            afterCommit.set(new ArrayList<>());
            List<Runnable> committed;
            try {
                work.run();
                connection.commit();
                committed = afterCommit.get();
            } catch (RuntimeException | Error e) {
                rollback(connection, e);
                throw e;
            } finally {
                current.remove();
                afterCommit.remove();
                restoreAutoCommit(connection, autoCommit);
            }
            committed.forEach(Runnable::run);
        } catch (SQLException e) {
            throw new AccountingStorageException("The transaction failed", e);
        }
    }

    @Override
    public void afterCommit(Runnable action) {
        List<Runnable> waiting = afterCommit.get();
        if (waiting != null) {
            waiting.add(action); // inside a transaction: wait for its commit
        } else {
            action.run();
        }
    }

    /** Puts auto-commit back without hiding the exception that may already be on its way. */
    private static void restoreAutoCommit(Connection connection, boolean autoCommit) {
        try {
            connection.setAutoCommit(autoCommit);
        } catch (SQLException ignored) {
            // the connection is closed next; a failure here must not hide the real one
        }
    }

    /** Runs a read on the current transaction's connection, or on a connection of its own. */
    public <T> T read(Work<T> work) {
        Connection connection = current.get();
        try {
            if (connection != null) {
                return work.apply(connection);
            }
            try (Connection own = dataSource.getConnection()) {
                return work.apply(schema.wrap(own));
            }
        } catch (SQLException e) {
            throw new AccountingStorageException("Reading from the database failed", e);
        }
    }

    /**
     * Runs a save in the current transaction, or in a transaction of its own. In the application's
     * transactions, it runs on the application's current connection and leaves committing to it.
     */
    public void write(Work<?> work) {
        if (managed) {
            try (Connection connection = dataSource.getConnection()) {
                work.apply(schema.wrap(connection));
            } catch (SQLException e) {
                throw new AccountingStorageException("Writing to the database failed", e);
            }
            return;
        }
        inTransaction(() -> {
            try {
                work.apply(current.get());
            } catch (SQLException e) {
                throw new AccountingStorageException("Writing to the database failed", e);
            }
        });
    }

    // ---- statements

    public static int update(Connection connection, String sql, Object... params) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            bind(statement, params);
            return statement.executeUpdate();
        }
    }

    public static <T> List<T> query(Connection connection, String sql, Rows<T> rows, Object... params) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            bind(statement, params);
            try (ResultSet result = statement.executeQuery()) {
                List<T> found = new ArrayList<>();
                while (result.next()) {
                    found.add(rows.map(result));
                }
                return found;
            }
        }
    }

    private static void bind(PreparedStatement statement, Object[] params) throws SQLException {
        for (int i = 0; i < params.length; i++) {
            int index = i + 1;
            switch (params[i]) {
                case null -> statement.setNull(index, Types.VARCHAR);
                case Null typed -> statement.setNull(index, typed.sqlType());
                case String s -> statement.setString(index, s);
                case BigDecimal d -> statement.setBigDecimal(index, d);
                case Integer n -> statement.setInt(index, n);
                case Long n -> statement.setLong(index, n);
                case Boolean b -> statement.setBoolean(index, b);
                case LocalDate d -> statement.setDate(index, Date.valueOf(d));
                case Instant t -> statement.setTimestamp(index, Timestamp.from(t), utc());
                case UUID u -> statement.setString(index, u.toString());
                case Enum<?> e -> statement.setString(index, e.name());
                default -> throw new IllegalArgumentException("Cannot bind " + params[i].getClass().getName());
            }
        }
    }

    // ---- typed nulls and reading

    public static Object date(LocalDate date) {
        return date == null ? new Null(Types.DATE) : date;
    }

    public static Object decimal(BigDecimal amount) {
        return amount == null ? new Null(Types.DECIMAL) : amount;
    }

    public static Object text(String value) {
        return value == null ? new Null(Types.VARCHAR) : value;
    }

    public static Object timestamp(Instant instant) {
        return instant == null ? new Null(Types.TIMESTAMP) : instant;
    }

    public static LocalDate getDate(ResultSet row, String column) throws SQLException {
        Date date = row.getDate(column);
        return date == null ? null : date.toLocalDate();
    }

    public static Instant getInstant(ResultSet row, String column) throws SQLException {
        Timestamp timestamp = row.getTimestamp(column, utc());
        return timestamp == null ? null : timestamp.toInstant();
    }

    /** An exact amount without the column's padding zeros: 100.500000000000000000 becomes 100.5. */
    public static BigDecimal getAmount(ResultSet row, String column) throws SQLException {
        BigDecimal amount = row.getBigDecimal(column);
        if (amount == null) {
            return null;
        }
        BigDecimal stripped = amount.stripTrailingZeros();
        return stripped.scale() < 0 ? stripped.setScale(0) : stripped;
    }

    public static UUID getUuid(ResultSet row, String column) throws SQLException {
        String value = row.getString(column);
        return value == null ? null : UUID.fromString(value);
    }

    /** Times are stored in UTC, so they read back the same whatever the server's time zone. */
    private static java.util.Calendar utc() {
        return java.util.Calendar.getInstance(java.util.TimeZone.getTimeZone("UTC"));
    }

    private static void rollback(Connection connection, Throwable cause) {
        try {
            connection.rollback();
        } catch (SQLException e) {
            cause.addSuppressed(e);
        }
    }
}
