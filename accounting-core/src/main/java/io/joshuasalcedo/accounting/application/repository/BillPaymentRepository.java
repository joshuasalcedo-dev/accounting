package io.joshuasalcedo.accounting.application.repository;

import io.joshuasalcedo.accounting.domain.liability.bill.BillId;
import io.joshuasalcedo.accounting.domain.liability.payment.Payment;
import io.joshuasalcedo.accounting.domain.liability.payment.PaymentId;

import java.util.List;

/** Port for storing payments made on bills. */
public interface BillPaymentRepository extends Repository<Payment, PaymentId> {
    /** The payments made on a bill, in order. */
    List<Payment> findByBill(BillId bill);
}
