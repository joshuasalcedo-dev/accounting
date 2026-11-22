package io.joshuasalcedo.accounting.application.repository;

import io.joshuasalcedo.accounting.domain.income.invoice.InvoiceId;
import io.joshuasalcedo.accounting.domain.income.payment.Payment;
import io.joshuasalcedo.accounting.domain.income.payment.PaymentId;

import java.util.List;

/** Port for storing payments received on invoices. */
public interface InvoicePaymentRepository extends Repository<Payment, PaymentId> {
    /** The payments received on an invoice, in order. */
    List<Payment> findByInvoice(InvoiceId invoice);
}
