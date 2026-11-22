package io.joshuasalcedo.accounting.application.repository;

import io.joshuasalcedo.accounting.domain.contact.vendor.Vendor;
import io.joshuasalcedo.accounting.domain.contact.vendor.VendorId;
import io.joshuasalcedo.accounting.domain.core.account.ChartOfAccountsId;

import java.util.List;

/** Port for storing vendors. */
public interface VendorRepository extends Repository<Vendor, VendorId> {
    /** Every vendor in one set of books, by name. */
    List<Vendor> findByChart(ChartOfAccountsId chartId);
}
