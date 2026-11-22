package io.joshuasalcedo.accounting.application.repository;

import io.joshuasalcedo.accounting.domain.catalog.Product;
import io.joshuasalcedo.accounting.domain.catalog.ProductId;
import io.joshuasalcedo.accounting.domain.core.account.ChartOfAccountsId;

import java.util.List;
import java.util.Optional;

/** Port for storing the catalog's products. */
public interface ProductRepository extends Repository<Product, ProductId> {
    /** Every product in one set of books' catalog, by code. */
    List<Product> findByChart(ChartOfAccountsId chartId);

    /** The product with this code in one set of books' catalog. */
    Optional<Product> findByCode(ChartOfAccountsId chartId, String code);
}
