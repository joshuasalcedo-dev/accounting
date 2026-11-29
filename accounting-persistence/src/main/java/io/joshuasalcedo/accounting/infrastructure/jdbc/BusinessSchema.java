package io.joshuasalcedo.accounting.infrastructure.jdbc;

import io.joshuasalcedo.accounting.application.BusinessPorts;
import io.joshuasalcedo.accounting.application.dto.TaxAccounts;

/** The business side of the books on JDBC: its tables' script, and its repositories on a {@link Jdbc}. */
public final class BusinessSchema {

    /** The CREATE TABLE statements of the business tables, as a class-path resource. */
    public static final String SCRIPT = GeneratedTables.SCHEMA;

    private BusinessSchema() {
    }

    /** The business repositories, kept through {@code jdbc} (so in its transactions), with VAT on {@code taxes}. */
    public static BusinessPorts ports(Jdbc jdbc, TaxAccounts taxes) {
        return new BusinessPorts(new JdbcVendorRepository(jdbc), new JdbcCustomerRepository(jdbc), new JdbcAgentRepository(jdbc),
                new JdbcPrincipalRepository(jdbc), new JdbcProductRepository(jdbc), new JdbcBillRepository(jdbc),
                new JdbcInvoiceRepository(jdbc), new JdbcBillPaymentRepository(jdbc), new JdbcInvoicePaymentRepository(jdbc), taxes);
    }
}
