package io.joshuasalcedo.accounting.infrastructure.jdbc;

import io.joshuasalcedo.accounting.application.repository.AgentRepository;
import io.joshuasalcedo.accounting.application.repository.BillPaymentRepository;
import io.joshuasalcedo.accounting.application.repository.BillRepository;
import io.joshuasalcedo.accounting.application.repository.CustomerRepository;
import io.joshuasalcedo.accounting.application.repository.InvoicePaymentRepository;
import io.joshuasalcedo.accounting.application.repository.InvoiceRepository;
import io.joshuasalcedo.accounting.application.repository.PrincipalRepository;
import io.joshuasalcedo.accounting.application.repository.ProductRepository;
import io.joshuasalcedo.accounting.application.repository.VendorRepository;
import io.joshuasalcedo.accounting.codegen.Column;
import io.joshuasalcedo.accounting.codegen.Finder;
import io.joshuasalcedo.accounting.codegen.JdbcRepository;
import io.joshuasalcedo.accounting.domain.catalog.Product;
import io.joshuasalcedo.accounting.domain.contact.agent.Agent;
import io.joshuasalcedo.accounting.domain.contact.customer.Customer;
import io.joshuasalcedo.accounting.domain.contact.principal.Principal;
import io.joshuasalcedo.accounting.domain.contact.vendor.Vendor;
import io.joshuasalcedo.accounting.domain.income.invoice.Invoice;
import io.joshuasalcedo.accounting.domain.liability.bill.Bill;

/**
 * Where the business side of the books is kept: one table per kind, its JDBC repository written at build time by
 * accounting-codegen from these declarations ({@code JdbcVendorRepository}, {@code JdbcBillRepository}, ...). A table
 * keeps each thing's snapshot as JSON, with the columns it is looked up by.
 */
final class BusinessTables {

    private BusinessTables() {
    }

    @JdbcRepository(table = "vendor", port = VendorRepository.class, aggregate = Vendor.class, snapshot = Vendor.Snapshot.class,
            columns = @Column(name = "name", path = "name"),
            finders = @Finder(method = "findByChart", columns = "chart_id", orderBy = "name, id"))
    interface Vendors {
    }

    @JdbcRepository(table = "customer", port = CustomerRepository.class, aggregate = Customer.class, snapshot = Customer.Snapshot.class,
            columns = @Column(name = "name", path = "name"),
            finders = @Finder(method = "findByChart", columns = "chart_id", orderBy = "name, id"))
    interface Customers {
    }

    @JdbcRepository(table = "sales_agent", port = AgentRepository.class, aggregate = Agent.class, snapshot = Agent.Snapshot.class,
            columns = @Column(name = "name", path = "name"),
            finders = @Finder(method = "findByChart", columns = "chart_id", orderBy = "name, id"))
    interface Agents {
    }

    @JdbcRepository(table = "principal", port = PrincipalRepository.class, aggregate = Principal.class, snapshot = Principal.Snapshot.class,
            columns = @Column(name = "name", path = "name"),
            finders = @Finder(method = "findByChart", columns = "chart_id", orderBy = "name, id"))
    interface Principals {
    }

    @JdbcRepository(table = "product", port = ProductRepository.class, aggregate = Product.class, snapshot = Product.Snapshot.class,
            columns = {@Column(name = "code", path = "code"), @Column(name = "status", path = "status")},
            finders = {@Finder(method = "findByChart", columns = "chart_id", orderBy = "code"),
                       @Finder(method = "findByCode", columns = {"chart_id", "code"}, ignoreCase = true)})
    interface Products {
    }

    @JdbcRepository(table = "bill", port = BillRepository.class, aggregate = Bill.class, snapshot = Bill.Snapshot.class,
            columns = {@Column(name = "vendor_id", path = "vendorId"), @Column(name = "bill_date", path = "billDate"),
                       @Column(name = "due_date", path = "dueDate"), @Column(name = "status", path = "status")},
            finders = @Finder(method = "findByVendor", columns = "vendor_id", orderBy = "bill_date, id"))
    interface Bills {
    }

    @JdbcRepository(table = "invoice", port = InvoiceRepository.class, aggregate = Invoice.class, snapshot = Invoice.Snapshot.class,
            columns = {@Column(name = "customer_id", path = "customerId"), @Column(name = "agent_id", path = "agent"),
                       @Column(name = "number", path = "number"), @Column(name = "invoice_date", path = "date"),
                       @Column(name = "due_date", path = "dueDate"), @Column(name = "status", path = "status")},
            finders = @Finder(method = "findByCustomer", columns = "customer_id", orderBy = "invoice_date, id"))
    interface Invoices {
    }

    @JdbcRepository(table = "bill_payment", port = BillPaymentRepository.class,
            aggregate = io.joshuasalcedo.accounting.domain.liability.payment.Payment.class,
            snapshot = io.joshuasalcedo.accounting.domain.liability.payment.Payment.Snapshot.class,
            columns = {@Column(name = "bill_id", path = "bill"), @Column(name = "payment_no", path = "number"),
                       @Column(name = "paid_on", path = "date")},
            finders = @Finder(method = "findByBill", columns = "bill_id", orderBy = "payment_no"))
    interface BillPayments {
    }

    @JdbcRepository(table = "invoice_payment", port = InvoicePaymentRepository.class,
            aggregate = io.joshuasalcedo.accounting.domain.income.payment.Payment.class,
            snapshot = io.joshuasalcedo.accounting.domain.income.payment.Payment.Snapshot.class,
            columns = {@Column(name = "invoice_id", path = "invoice"), @Column(name = "payment_no", path = "number"),
                       @Column(name = "paid_on", path = "date")},
            finders = @Finder(method = "findByInvoice", columns = "invoice_id", orderBy = "payment_no"))
    interface InvoicePayments {
    }
}
