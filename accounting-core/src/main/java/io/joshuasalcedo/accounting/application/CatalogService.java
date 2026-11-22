package io.joshuasalcedo.accounting.application;

import io.joshuasalcedo.accounting.domain.DomainEvent;
import io.joshuasalcedo.accounting.domain.catalog.Product;
import io.joshuasalcedo.accounting.domain.catalog.ProductForm;
import io.joshuasalcedo.accounting.domain.catalog.ProductId;
import io.joshuasalcedo.accounting.domain.core.account.AccountId;
import io.joshuasalcedo.accounting.domain.core.account.ChartOfAccountsId;
import io.joshuasalcedo.accounting.domain.liability.tax.VatRate;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;

/** The catalog: the products the business sells, and buys to sell or to make. Each change publishes its events. */
public final class CatalogService extends BusinessUseCase {

    public CatalogService(AccountingPorts ports, BusinessPorts business, AccountingService accounting) {
        super(ports, business, accounting);
    }

    /** Adds a product; its code must be new in the catalog. */
    public Product addProduct(ChartOfAccountsId chartId, String code, String name, ProductForm form, AccountId incomeAccount,
                              AccountId cogsAccount, BigDecimal price, VatRate vat) {
        return change(events -> {
            if (business.products().findByCode(chartId, code).isPresent()) {
                throw new IllegalStateException("The catalog already has a product " + code.strip());
            }
            Product product = Product.create(chartId, code, name, form, incomeAccount, cogsAccount, price, vat);
            save(product, events);
            return product;
        });
    }

    /**
     * Changes a product: {@code change} may rename or reprice it, change its accounts, add a recipe, link suppliers,
     * set attributes, discontinue it. A new code must still be new in the catalog.
     */
    public Product changeProduct(ProductId id, Consumer<Product> change) {
        return change(events -> {
            Product product = business.products().findById(id).orElseThrow(() -> notFound("product", id));
            change.accept(product);
            business.products().findByCode(product.chartId(), product.code())
                    .filter(other -> !other.id().equals(id))
                    .ifPresent(other -> {
                        throw new IllegalStateException("The catalog already has a product " + product.code());
                    });
            save(product, events);
            return product;
        });
    }

    public Optional<Product> product(ProductId id) {
        return business.products().findById(id);
    }

    public Optional<Product> product(ChartOfAccountsId chartId, String code) {
        return business.products().findByCode(chartId, code);
    }

    public List<Product> products(ChartOfAccountsId chartId) {
        return business.products().findByChart(chartId);
    }

    private void save(Product product, List<DomainEvent> events) {
        business.products().save(product);
        events.addAll(product.pullEvents());
    }
}
