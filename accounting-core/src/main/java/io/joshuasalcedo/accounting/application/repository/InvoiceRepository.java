package io.joshuasalcedo.accounting.application.repository;

import io.joshuasalcedo.accounting.domain.contact.customer.CustomerId;
import io.joshuasalcedo.accounting.domain.income.invoice.Invoice;
import io.joshuasalcedo.accounting.domain.income.invoice.InvoiceId;

import java.util.List;

/** Port for storing invoices. */
public interface InvoiceRepository extends Repository<Invoice, InvoiceId> {
    /** A customer's invoices, oldest first. */
    List<Invoice> findByCustomer(CustomerId customer);
}
