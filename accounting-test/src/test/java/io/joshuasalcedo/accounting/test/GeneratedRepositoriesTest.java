package io.joshuasalcedo.accounting.test;

import io.joshuasalcedo.accounting.application.BusinessPorts;
import io.joshuasalcedo.accounting.domain.catalog.Product;
import io.joshuasalcedo.accounting.domain.catalog.ProductForm;
import io.joshuasalcedo.accounting.domain.core.account.AccountId;
import io.joshuasalcedo.accounting.domain.core.account.ChartOfAccountsId;
import io.joshuasalcedo.accounting.domain.liability.tax.VatRate;
import io.joshuasalcedo.accounting.infrastructure.AccountingStorage;
import io.joshuasalcedo.accounting.infrastructure.AccountingStorageException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The repositories accounting-codegen writes keep a thing exactly as it was, its forms and attributes included, and
 * refuse a change made to a copy that is no longer the latest.
 */
class GeneratedRepositoriesTest {

    static final ChartOfAccountsId BOOKS = new ChartOfAccountsId(UUID.randomUUID());
    static final AccountId SALES = new AccountId("40000");
    static final AccountId COST_OF_SALES = new AccountId("50000");
    static final AccountId FINISHED_GOODS = new AccountId("13100");

    BusinessPorts business;

    @BeforeEach
    void setUp() {
        business = AccountingStorage.builder()
                .url("jdbc:h2:mem:generated-" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1", "sa", "")
                .open().business();
    }

    @Test
    void aManufacturedProductComesBackAsItWasKept() {
        Product flour = Product.create(BOOKS, "FLOUR", "Flour, 1 kg", new ProductForm.Stocked(new AccountId("13000")),
                                       SALES, COST_OF_SALES, null, null);
        ProductForm.Recipe recipe = new ProductForm.Recipe(LocalDate.of(2026, 6, 1),
                List.of(new ProductForm.Recipe.Component(flour.id(), new BigDecimal("0.250"))), new BigDecimal("24"));
        Product buns = Product.create(BOOKS, "BUN-24", "Tray of buns \"classic\"",
                new ProductForm.Manufactured(ProductForm.Manufactured.Assembly.BUILT_TO_STOCK, FINISHED_GOODS, List.of(recipe)),
                SALES, COST_OF_SALES, new BigDecimal("240.00"), VatRate.of("12"));
        buns.setAttributes(Map.of("shelf life", "3 days", "allergens", "gluten\nsesame"));
        business.products().save(flour);
        business.products().save(buns);

        Product found = business.products().findByCode(BOOKS, "bun-24").orElseThrow();

        Product.Snapshot kept = found.snapshot();
        Product.Snapshot original = buns.snapshot();
        assertThat(kept.form()).isEqualTo(original.form());
        assertThat(kept.price()).isEqualTo(new BigDecimal("240.00")); // the scale too
        assertThat(kept.vat()).isEqualTo(original.vat());
        assertThat(kept.name()).isEqualTo("Tray of buns \"classic\"");
        assertThat(kept.attributes()).containsExactlyInAnyOrderEntriesOf(original.attributes());
        assertThat(business.products().findByChart(BOOKS)).extracting(Product::code).containsExactly("BUN-24", "FLOUR");
    }

    @Test
    void aChangeToACopyThatIsNoLongerTheLatestIsRefused() {
        Product tea = Product.create(BOOKS, "TEA", "Tea", new ProductForm.Service(), SALES, COST_OF_SALES, null, null);
        business.products().save(tea);
        Product first = business.products().findById(tea.id()).orElseThrow();
        Product second = business.products().findById(tea.id()).orElseThrow();

        first.setAttribute("origin", "Benguet");
        business.products().save(first);
        second.setAttribute("origin", "Batangas");

        assertThatThrownBy(() -> business.products().save(second))
                .isInstanceOfSatisfying(AccountingStorageException.class, e -> assertThat(e.isConflict()).isTrue());
        assertThat(business.products().findById(tea.id()).orElseThrow().attributes()).containsEntry("origin", "Benguet");
    }
}
