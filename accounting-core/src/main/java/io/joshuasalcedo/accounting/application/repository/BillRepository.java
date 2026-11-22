package io.joshuasalcedo.accounting.application.repository;

import io.joshuasalcedo.accounting.domain.contact.vendor.VendorId;
import io.joshuasalcedo.accounting.domain.liability.bill.Bill;
import io.joshuasalcedo.accounting.domain.liability.bill.BillId;

import java.util.List;

/** Port for storing bills. */
public interface BillRepository extends Repository<Bill, BillId> {
    /** A vendor's bills, oldest first. */
    List<Bill> findByVendor(VendorId vendor);
}
