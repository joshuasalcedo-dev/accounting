package io.joshuasalcedo.accounting.contract;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.service.annotation.GetExchange;
import org.springframework.web.service.annotation.HttpExchange;
import org.springframework.web.service.annotation.PatchExchange;
import org.springframework.web.service.annotation.PostExchange;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * Principals: whom the business sells for, as their agent. Their share of what it sold for them is theirs, owed to
 * them until it is remitted.
 */
@HttpExchange(url = "/accounting", accept = "application/json")
public interface PrincipalApi {

    @PostExchange(url = "/charts/{chartId}/principals", contentType = "application/json")
    PrincipalView addPrincipal(@PathVariable("chartId") UUID chartId, @Valid @RequestBody NewPrincipal principal);

    @GetExchange("/charts/{chartId}/principals")
    List<PrincipalView> principals(@PathVariable("chartId") UUID chartId);

    @GetExchange("/principals/{id}")
    PrincipalView principal(@PathVariable("id") UUID id);

    /** Changes what is given; what is left out (null) stays as it is. */
    @PatchExchange(url = "/principals/{id}", contentType = "application/json")
    PrincipalView changePrincipal(@PathVariable("id") UUID id, @Valid @RequestBody PrincipalChange change);

    /** Remits what is owed to the principal, from {@code account}. */
    @PostExchange(url = "/principals/{id}/remittances", contentType = "application/json")
    Remittance remit(@PathVariable("id") UUID id, @Valid @RequestBody PaymentRequest payment);

    /** @param dueAccount where what is owed to it is kept, e.g. 22900 */
    record NewPrincipal(@NotBlank String name, @NotBlank String dueAccount) {
    }

    record PrincipalChange(String name) {
    }

    /** Its share of one invoice. */
    record Share(UUID invoiceId, String invoiceNumber, LocalDate date, BigDecimal amount) {
    }

    record Remittance(UUID principalId, int number, LocalDate date, BigDecimal amount, String paidFrom) {
    }

    record PrincipalView(UUID id, UUID chartId, String name, String dueAccount, BigDecimal collected, BigDecimal remitted,
                         BigDecimal owed, List<Share> shares, List<Remittance> remittances, long version) {
    }
}
