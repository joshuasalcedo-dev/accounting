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

/** Customers: who the business sells to. A customer keeps track of its invoices: what it owes, and what is overdue. */
@HttpExchange(url = "/accounting", accept = "application/json")
public interface CustomerApi {

    @PostExchange(url = "/charts/{chartId}/customers", contentType = "application/json")
    CustomerView addCustomer(@PathVariable("chartId") UUID chartId, @Valid @RequestBody NewCustomer customer);

    @GetExchange("/charts/{chartId}/customers")
    List<CustomerView> customers(@PathVariable("chartId") UUID chartId);

    @GetExchange("/customers/{id}")
    CustomerView customer(@PathVariable("id") UUID id);

    /** Changes what is given; what is left out (null) stays as it is. */
    @PatchExchange(url = "/customers/{id}", contentType = "application/json")
    CustomerView changeCustomer(@PathVariable("id") UUID id, @Valid @RequestBody CustomerChange change);

    /** @param receivableAccount where what it owes is kept, e.g. 11000 */
    record NewCustomer(@NotBlank String name, @PositiveOrZero int termsDays, @NotBlank String receivableAccount) {
    }

    record CustomerChange(String name, @PositiveOrZero Integer termsDays, String receivableAccount) {
    }

    record CustomerView(UUID id, UUID chartId, String name, int termsDays, String receivableAccount, BigDecimal owes,
                        BigDecimal overdue, List<DocumentRef> invoices, long version) {
    }
}
