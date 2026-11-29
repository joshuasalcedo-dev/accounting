package io.joshuasalcedo.accounting.codegen;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Asks for a JDBC repository: a class that implements {@link #port}, keeping each {@link #aggregate} in the table
 * {@link #table} as its {@link #snapshot} (a record). The generated class is named {@code Jdbc<Port>} and placed next
 * to the type this annotates; its table's {@code CREATE TABLE} goes into {@code db/generated-schema.sql}.
 * <p>
 * The table has a column for the snapshot's {@code id}, its {@code chartId} and {@code version} when it has them, each
 * of {@link #columns}, and the whole snapshot as JSON ({@code body}). A snapshot with a {@code version} is saved with
 * optimistic locking. Every method of the port other than {@code save} and {@code findById} needs a {@link Finder}.
 * <p>
 * A snapshot may hold records, enums, sealed interfaces of records, lists, sets and maps (by text) of those, and plain
 * values: text, numbers, amounts, dates, instants, UUIDs. Anything else is refused when the build runs.
 */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.SOURCE)
public @interface JdbcRepository {

    /** The table, e.g. {@code bill}. */
    String table();

    /** The repository port to implement. */
    Class<?> port();

    /** What is stored: it has {@code snapshot()}, and a static {@code restore(Snapshot)}. */
    Class<?> aggregate();

    /** Its snapshot record. */
    Class<? extends Record> snapshot();

    /** Columns besides id, chart id, version and body: what the finders look things up by. */
    Column[] columns() default {};

    /** How each of the port's look-up methods finds things. */
    Finder[] finders() default {};
}
