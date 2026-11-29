package io.joshuasalcedo.accounting.contract;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.PositiveOrZero;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.service.annotation.GetExchange;
import org.springframework.web.service.annotation.HttpExchange;
import org.springframework.web.service.annotation.PatchExchange;
import org.springframework.web.service.annotation.PostExchange;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

/**
 * Vendors: who the business buys from. A vendor keeps track of its bills: what is owed to it, and what of that is
 * overdue (as of today).
 */
@HttpExchange(url = "/accounting", accept = "application/json")
public interface VendorApi {

    @PostExchange(url = "/charts/{chartId}/vendors", contentType = "application/json")
    VendorView addVendor(@PathVariable("chartId") UUID chartId, @Valid @RequestBody NewVendor vendor);

    @GetExchange("/charts/{chartId}/vendors")
    List<VendorView> vendors(@PathVariable("chartId") UUID chartId);

    @GetExchange("/vendors/{id}")
    VendorView vendor(@PathVariable("id") UUID id);

    /** Changes what is given; what is left out (null) stays as it is. */
    @PatchExchange(url = "/vendors/{id}", contentType = "application/json")
    VendorView changeVendor(@PathVariable("id") UUID id, @Valid @RequestBody VendorChange change);

    /**
     * @param termsDays             days a bill has before it is due, e.g. 30
     * @param payableAccount        where what is owed to it is kept, e.g. 20000
     * @param defaultExpenseAccount where its bills usually go; none when null
     * @param vatRegistered         whether it charges VAT that may be claimed back
     */
    record NewVendor(@NotBlank String name, @PositiveOrZero int termsDays, @NotBlank String payableAccount,
                     String defaultExpenseAccount, boolean vatRegistered) {
    }

    record VendorChange(String name, @PositiveOrZero Integer termsDays, String payableAccount, String defaultExpenseAccount,
                        Boolean vatRegistered) {
    }

    record VendorView(UUID id, UUID chartId, String name, int termsDays, String payableAccount, String defaultExpenseAccount,
                      boolean vatRegistered, BigDecimal owed, BigDecimal overdue, List<DocumentRef> bills, long version) {
    }
}
