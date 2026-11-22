package io.joshuasalcedo.accounting.application.repository;

import io.joshuasalcedo.accounting.domain.contact.customer.Customer;
import io.joshuasalcedo.accounting.domain.contact.customer.CustomerId;
import io.joshuasalcedo.accounting.domain.core.account.ChartOfAccountsId;

import java.util.List;

/** Port for storing customers. */
public interface CustomerRepository extends Repository<Customer, CustomerId> {
    /** Every customer in one set of books, by name. */
    List<Customer> findByChart(ChartOfAccountsId chartId);
}
