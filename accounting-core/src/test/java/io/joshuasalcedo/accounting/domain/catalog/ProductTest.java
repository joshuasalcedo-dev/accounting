package io.joshuasalcedo.accounting.domain.catalog;

import io.joshuasalcedo.accounting.domain.contact.vendor.VendorId;
import io.joshuasalcedo.accounting.domain.core.account.AccountId;
import io.joshuasalcedo.accounting.domain.core.account.ChartOfAccountsId;
import io.joshuasalcedo.accounting.domain.liability.tax.VatRate;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static io.joshuasalcedo.accounting.domain.catalog.ProductForm.Manufactured.Assembly.ASSEMBLED_ON_SALE;
import static io.joshuasalcedo.accounting.domain.catalog.ProductForm.Manufactured.Assembly.BUILT_TO_STOCK;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The catalog: products in their forms, each with its income and cost-of-goods-sold accounts and its suppliers. */
class ProductTest {

    static final ChartOfAccountsId BOOKS = ChartOfAccountsId.newId();
    static final AccountId SALES = new AccountId("40100");
    static final AccountId SERVICE_INCOME = new AccountId("40200");
    static final AccountId COGS = new AccountId("50000");
    static final AccountId INVENTORY = new AccountId("12000");
    static final AccountId FINISHED_GOODS = new AccountId("12200");
    static final LocalDate JAN_1 = LocalDate.of(2026, 1, 1);

    Product stocked(String code) {
        return Product.create(BOOKS, code, code, new ProductForm.Stocked(INVENTORY), SALES, COGS, new BigDecimal("100.00"), VatRate.of("12"));
    }

    @Test
    void eachFormSaysWhetherItIsKeptInStock() {
        assertThat(stocked("FLOUR-1KG").stocked()).isTrue();
        assertThat(Product.create(BOOKS, "INSTALL", "Installation", new ProductForm.Service(), SERVICE_INCOME, COGS, null, null).stocked()).isFalse();
        assertThat(Product.create(BOOKS, "EBOOK", "Recipe e-book", ProductForm.Digital.unlimited(), SALES, COGS, null, null).stocked()).isFalse();
        Product flour = stocked("FLOUR-1KG");
        var recipe = new ProductForm.Recipe(JAN_1, List.of(new ProductForm.Recipe.Component(flour.id(), new BigDecimal("2"))), new BigDecimal("24"));
        assertThat(new ProductForm.Manufactured(BUILT_TO_STOCK, FINISHED_GOODS, List.of(recipe)).stocked()).isTrue();
        assertThat(new ProductForm.Manufactured(ASSEMBLED_ON_SALE, null, List.of(recipe)).stocked()).as("its components are").isFalse();
        assertThatThrownBy(() -> new ProductForm.Manufactured(BUILT_TO_STOCK, null, List.of(recipe))).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void aManufacturedProductMakesWithTheRecipeInForceOnTheDay() {
        Product flour = stocked("FLOUR-1KG");
        Product sugar = stocked("SUGAR-1KG");
        var first = new ProductForm.Recipe(JAN_1, List.of(new ProductForm.Recipe.Component(flour.id(), new BigDecimal("2"))), new BigDecimal("24"));
        Product buns = Product.create(BOOKS, "BUNS", "Sweet buns", new ProductForm.Manufactured(BUILT_TO_STOCK, FINISHED_GOODS, List.of(first)),
                                      SALES, COGS, new BigDecimal("15.00"), null);

        var second = new ProductForm.Recipe(LocalDate.of(2026, 3, 1), List.of(
                new ProductForm.Recipe.Component(flour.id(), new BigDecimal("2")),
                new ProductForm.Recipe.Component(sugar.id(), new BigDecimal("0.5"))), new BigDecimal("24"));
        buns.addRecipe(second);

        var made = (ProductForm.Manufactured) buns.form();
        assertThat(made.recipeOn(LocalDate.of(2026, 2, 15))).contains(first);
        assertThat(made.recipeOn(LocalDate.of(2026, 3, 2))).contains(second);
        assertThat(made.recipeOn(LocalDate.of(2025, 12, 31))).isEmpty();
        assertThat(second.perUnit().getFirst().quantity()).isEqualByComparingTo("0.083333");
        assertThatThrownBy(() -> buns.addRecipe(new ProductForm.Recipe(JAN_1.plusDays(1),
                List.of(new ProductForm.Recipe.Component(buns.id(), BigDecimal.ONE)), BigDecimal.ONE)))
                .as("not one of its own components").isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> flour.addRecipe(first)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void aProductIsBoughtFromItsSuppliersOnePreferred() {
        Product flour = stocked("FLOUR-1KG");
        VendorId mill = VendorId.newId();
        VendorId wholesaler = VendorId.newId();

        flour.linkSupplier(new Product.Supply(mill, "M-FL-01", null, true));
        flour.boughtAt(wholesaler, new BigDecimal("52.00"));
        flour.boughtAt(mill, new BigDecimal("48.50"));
        flour.linkSupplier(new Product.Supply(wholesaler, "W-778", new BigDecimal("52.00"), true));

        assertThat(flour.suppliers()).hasSize(2);
        assertThat(flour.preferredSupplier().orElseThrow().vendor()).isEqualTo(wholesaler);
        assertThat(flour.suppliers().stream().filter(Product.Supply::preferred)).hasSize(1);
        assertThat(flour.suppliers().stream().filter(s -> s.vendor().equals(mill)).findFirst().orElseThrow().lastCost())
                .isEqualByComparingTo("48.50");
    }

    @Test
    void theBusinessAddsItsOwnAttributesToAProduct() {
        Product shirt = Product.create(BOOKS, "SHIRT-RED-XL", "Polo shirt", new ProductForm.Stocked(INVENTORY), SALES, COGS,
                                       new BigDecimal("499.00"), VatRate.of("12"));
        shirt.pullEvents();

        shirt.setAttribute("colour", "red");
        shirt.setAttribute("size", "XL");
        shirt.setAttributes(java.util.Map.of("brand", "Acme"));
        shirt.setAttribute("colour", "maroon");
        shirt.setAttribute("colour", "maroon");
        shirt.removeAttribute("brand");

        assertThat(shirt.attributes()).containsExactly(java.util.Map.entry("colour", "maroon"), java.util.Map.entry("size", "XL"));
        assertThat(shirt.attribute(" size ")).contains("XL");
        assertThat(shirt.pullEvents()).as("each change, but not setting the same value again").hasSize(5);
        assertThatThrownBy(() -> shirt.setAttribute(" ", "x")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> shirt.setAttributes(java.util.Map.of("ok", "1", "", "2"))).isInstanceOf(IllegalArgumentException.class);
        assertThat(shirt.attributes()).as("all or nothing").doesNotContainKey("ok");
        assertThatThrownBy(() -> shirt.attributes().put("x", "y")).isInstanceOf(UnsupportedOperationException.class);
        assertThat(Product.restore(shirt.snapshot()).attributes()).isEqualTo(shirt.attributes());
    }

    @Test
    void aDiscontinuedProductChangesNoMoreAndComesBackFromStorageAsItWas() {
        Product flour = stocked("FLOUR-1KG");
        flour.reprice(new BigDecimal("110.00"), VatRate.of("12"));
        flour.discontinue();

        assertThatThrownBy(() -> flour.reprice(BigDecimal.ONE, null)).isInstanceOf(IllegalStateException.class);
        assertThat(flour.pullEvents()).extracting(e -> e.getClass().getSimpleName())
                .containsExactly("ProductCreated", "ProductChanged", "ProductDiscontinued");
        assertThat(Product.restore(flour.snapshot()).snapshot()).isEqualTo(flour.snapshot());
    }
}
