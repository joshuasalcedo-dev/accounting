package io.joshuasalcedo.accounting.infrastructure.jdbc;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Puts the library's tables in a named database schema, e.g. {@code accounting}, so they sit next
 * to an application's own tables without clashing. Every SQL statement the library runs names its
 * tables plainly ({@code journal_entry}); this rewrites them to {@code accounting.journal_entry}
 * on the way to the database.
 */
public final class SchemaNames {

    /** Every table the library has: the books' own, and the business side's (written by accounting-codegen). */
    static final List<String> TABLES = java.util.stream.Stream.concat(java.util.stream.Stream.of("chart_of_accounts", "chart_currency", "account", "journal_entry",
            "journal_line", "journal_line_tag", "bank_account", "bank_transaction", "import_rule", "import_rule_bank_account",
            "import_rule_condition", "import_rule_share", "reconciliation", "reconciliation_item", "account_daily_total",
            "account_daily_tag_total"), GeneratedTables.NAMES.stream()).toList();

    private static final Pattern NAME = Pattern.compile("[A-Za-z_][A-Za-z0-9_]{0,62}");
    private static final Pattern TABLE = Pattern.compile("(?<![.\\w])(" + String.join("|", TABLES) + ")(?!\\w)");

    private final String schema;
    private final Map<String, String> rewritten = new ConcurrentHashMap<>();

    private SchemaNames(String schema) {
        this.schema = schema;
    }

    /**
     * @param schema the schema name, or null or blank for the connection's own default schema
     * @throws IllegalArgumentException if the name is not a plain SQL name
     */
    public static SchemaNames of(String schema) {
        if (schema == null || schema.isBlank()) {
            return new SchemaNames(null);
        }
        String name = schema.strip();
        if (!NAME.matcher(name).matches()) {
            throw new IllegalArgumentException("A schema name may only have letters, digits and _: " + schema);
        }
        return new SchemaNames(name);
    }

    public boolean isDefault() {
        return schema == null;
    }

    public String name() {
        return schema;
    }

    /** {@code sql} with every library table in the schema. */
    public String apply(String sql) {
        if (schema == null) {
            return sql;
        }
        return rewritten.computeIfAbsent(sql, s -> TABLE.matcher(s).replaceAll(Matcher.quoteReplacement(schema) + ".$1"));
    }

    /** {@code connection}, with every statement it prepares rewritten into the schema. */
    Connection wrap(Connection connection) {
        if (schema == null) {
            return connection;
        }
        return (Connection) Proxy.newProxyInstance(Connection.class.getClassLoader(), new Class<?>[]{Connection.class},
                (proxy, method, args) -> {
                    if (args != null && args.length > 0 && args[0] instanceof String sql
                            && (method.getName().equals("prepareStatement") || method.getName().equals("prepareCall"))) {
                        args = args.clone();
                        args[0] = apply(sql);
                    }
                    try {
                        return method.invoke(connection, args);
                    } catch (InvocationTargetException e) {
                        throw e.getCause();
                    }
                });
    }

    @Override
    public String toString() {
        return schema == null ? "(default schema)" : schema;
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof SchemaNames other && Objects.equals(schema, other.schema);
    }

    @Override
    public int hashCode() {
        return Objects.hashCode(schema);
    }
}
