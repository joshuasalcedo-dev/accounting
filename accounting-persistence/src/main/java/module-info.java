/**
 * Where the books are kept: the JDBC repositories, the balance store and the schema (PostgreSQL, and H2 for
 * tests), and {@link io.joshuasalcedo.accounting.infrastructure.AccountingStorage}, which connects them and gives
 * the application's {@code AccountingPorts}. The domain and the services are in {@code accounting-core}, which
 * knows nothing of databases.
 */
module io.joshuasalcedo.accounting.persistence {
    requires transitive io.joshuasalcedo.accounting.core;
    requires transitive java.sql;
    requires static io.joshuasalcedo.accounting.codegen; // build time only: the business repositories are written then
    exports io.joshuasalcedo.accounting.infrastructure;
}
