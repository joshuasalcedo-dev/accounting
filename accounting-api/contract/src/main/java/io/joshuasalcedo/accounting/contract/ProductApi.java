package io.joshuasalcedo.accounting.contract;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.service.annotation.DeleteExchange;
import org.springframework.web.service.annotation.GetExchange;
import org.springframework.web.service.annotation.HttpExchange;
import org.springframework.web.service.annotation.PatchExchange;
import org.springframework.web.service.annotation.PostExchange;
import org.springframework.web.service.annotation.PutExchange;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * The catalog: what the business sells (and buys to sell or to make from), each in its form (stocked, a service,
 * digital, manufactured from a recipe), with the accounts its sales and their cost go to, its suppliers, and attributes
 * of the business's own (size, colour, shelf life, ...).
 */
@HttpExchange(url = "/accounting", accept = "application/json")
public interface ProductApi {

    @PostExchange(url = "/charts/{chartId}/products", contentType = "application/json")
    ProductView addProduct(@PathVariable("chartId") UUID chartId, @Valid @RequestBody NewProduct product);

    @GetExchange("/charts/{chartId}/products")
    List<ProductView> products(@PathVariable("chartId") UUID chartId);

    /** The product with this code (SKU), regardless of case. */
    @GetExchange("/charts/{chartId}/products/by-code/{code}")
    ProductView productByCode(@PathVariable("chartId") UUID chartId, @PathVariable("code") String code);

    @GetExchange("/products/{id}")
    ProductView product(@PathVariable("id") UUID id);

    /** Changes what is given; what is left out (null) stays as it is. */
    @PatchExchange(url = "/products/{id}", contentType = "application/json")
    ProductView changeProduct(@PathVariable("id") UUID id, @Valid @RequestBody ProductChange change);

    /** Sets these attributes; one given as null is removed. Others stay as they are. */
    @PatchExchange(url = "/products/{id}/attributes", contentType = "application/json")
    ProductView changeAttributes(@PathVariable("id") UUID id, @RequestBody Map<String, String> attributes);

    /** A manufactured product's recipe from a day on; the one before it applies until then. */
    @PostExchange(url = "/products/{id}/recipes", contentType = "application/json")
    ProductView addRecipe(@PathVariable("id") UUID id, @Valid @RequestBody Recipe recipe);

    /** Links a vendor as a supplier of it, or changes how; a preferred one is the only preferred one. */
    @PutExchange(url = "/products/{id}/suppliers/{vendorId}", contentType = "application/json")
    ProductView linkSupplier(@PathVariable("id") UUID id, @PathVariable("vendorId") UUID vendorId, @Valid @RequestBody SupplyTerms terms);

    @DeleteExchange("/products/{id}/suppliers/{vendorId}")
    ProductView unlinkSupplier(@PathVariable("id") UUID id, @PathVariable("vendorId") UUID vendorId);

    /**
     * @param cogsAccount where what it cost goes when it is sold (for a service: what delivering it costs)
     * @param price       its list price before VAT; none when null
     * @param vatPercent  the VAT it is sold with, e.g. 12; none when null
     */
    record NewProduct(@NotBlank String code, @NotBlank String name, @NotNull @Valid Form form, @NotBlank String incomeAccount,
                      @NotBlank String cogsAccount, BigDecimal price, BigDecimal vatPercent) {
    }

    /** @param status ACTIVE again, or DISCONTINUED: no longer sold or bought, kept for what was */
    record ProductChange(String code, String name, BigDecimal price, BigDecimal vatPercent, String incomeAccount,
                         String cogsAccount, Status status) {
    }

    enum Status { ACTIVE, DISCONTINUED }

    enum Kind {
        /** Bought or made, and kept in stock on {@code inventoryAccount}. */
        STOCKED,
        SERVICE,
        /** Sold as a licence or download; {@code licences} limits how many, none for unlimited. */
        DIGITAL,
        /** Made from other products by {@code recipes}, built to stock or assembled when sold. */
        MANUFACTURED
    }

    enum Assembly { BUILT_TO_STOCK, ASSEMBLED_ON_SALE }

    /** A product's form: {@code kind}, and what that kind needs (the rest is left out). */
    record Form(@NotNull Kind kind, String inventoryAccount, Integer licences, Assembly assembly, @Valid List<Recipe> recipes) {
    }

    /**
     * @param from       the day it applies from
     * @param components what goes into one batch
     * @param yield      how many one batch makes, e.g. 1, or 24 for a tray of buns
     */
    record Recipe(@NotNull LocalDate from, @NotEmpty @Valid List<Component> components, @NotNull @Positive BigDecimal yield) {
    }

    record Component(@NotNull UUID product, @NotNull @Positive BigDecimal quantity) {
    }

    /** @param supplierCode the vendor's own code for it; none when null */
    record SupplyTerms(String supplierCode, BigDecimal lastCost, boolean preferred) {
    }

    record Supplier(UUID vendorId, String supplierCode, BigDecimal lastCost, boolean preferred) {
    }

    record ProductView(UUID id, UUID chartId, String code, String name, Form form, String incomeAccount, String cogsAccount,
                       BigDecimal price, BigDecimal vatPercent, List<Supplier> suppliers, Map<String, String> attributes,
                       Status status, long version) {
    }
}
