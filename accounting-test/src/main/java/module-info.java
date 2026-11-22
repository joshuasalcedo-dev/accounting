/**
 * Only here so the tests run as a separate module: they can reach exactly what an application
 * using the library can, nothing hidden.
 */
module io.joshuasalcedo.accounting.test {
    requires io.joshuasalcedo.accounting.core;
    requires io.joshuasalcedo.accounting.persistence;
    requires java.sql;
    requires java.logging;
}
