package io.joshuasalcedo.accounting.contract;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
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
 * Sales agents: who sell for the business on commission. An agent earns by its plan as the invoices it sold are posted
 * or paid; what it earned and was not paid out yet is owed to it.
 */
@HttpExchange(url = "/accounting", accept = "application/json")
public interface AgentApi {

    @PostExchange(url = "/charts/{chartId}/agents", contentType = "application/json")
    AgentView addAgent(@PathVariable("chartId") UUID chartId, @Valid @RequestBody NewAgent agent);

    @GetExchange("/charts/{chartId}/agents")
    List<AgentView> agents(@PathVariable("chartId") UUID chartId);

    @GetExchange("/agents/{id}")
    AgentView agent(@PathVariable("id") UUID id);

    /** Changes what is given; what is left out (null) stays as it is. A new plan counts from now on. */
    @PatchExchange(url = "/agents/{id}", contentType = "application/json")
    AgentView changeAgent(@PathVariable("id") UUID id, @Valid @RequestBody AgentChange change);

    /** Pays out commission owed to the agent, from {@code account}. */
    @PostExchange(url = "/agents/{id}/payouts", contentType = "application/json")
    Payout payOut(@PathVariable("id") UUID id, @Valid @RequestBody PaymentRequest payment);

    record NewAgent(@NotBlank String name, @NotNull @Valid CommissionPlan plan) {
    }

    record AgentChange(String name, @Valid CommissionPlan plan) {
    }

    /**
     * @param base           what the commission is a percent of
     * @param percent        e.g. 5
     * @param earnedOn       when it is earned
     * @param expenseAccount where the commission is an expense, e.g. 50100
     * @param payableAccount where it is owed until paid out, e.g. 22700
     */
    record CommissionPlan(@NotNull Base base, @NotNull BigDecimal percent, @NotNull EarnedOn earnedOn,
                          @NotBlank String expenseAccount, @NotBlank String payableAccount) {
    }

    enum Base {
        /** The price of the sale before VAT, even what is a principal's. */
        SALE,
        /** The business's own income from the sale. */
        INCOME
    }

    enum EarnedOn {
        /** All of it when the invoice is posted (taken back when it is voided). */
        INVOICE_POSTED,
        /** Each payment the customer makes earns its share. */
        INVOICE_PAID
    }

    /** @param clawback a commission taken back, as its invoice was voided */
    record Commission(UUID invoiceId, String invoiceNumber, LocalDate date, BigDecimal amount, boolean clawback) {
    }

    record Payout(UUID agentId, int number, LocalDate date, BigDecimal amount, String paidFrom) {
    }

    record AgentView(UUID id, UUID chartId, String name, CommissionPlan plan, BigDecimal earned, BigDecimal paid, BigDecimal owed,
                     List<Commission> commissions, List<Payout> payouts, long version) {
    }
}
