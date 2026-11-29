package io.joshuasalcedo.accounting.contract;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.service.annotation.GetExchange;
import org.springframework.web.service.annotation.HttpExchange;
import org.springframework.web.service.annotation.PostExchange;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * Invoices: what the business charges its customers. Posting one books what is owed, its income, output VAT, what of
 * it is a principal's, and its agent's commission; receiving its payments books the money in; voiding it reverses it.
 */
@HttpExchange(url = "/accounting", accept = "application/json")
public interface InvoiceApi {

    /** Enters an invoice; with {@code post}, posts it at once. */
    @PostExchange(url = "/invoices", contentType = "application/json")
    InvoiceView enterInvoice(@Valid @RequestBody NewInvoice invoice);

    @GetExchange("/invoices/{id}")
    InvoiceView invoice(@PathVariable("id") UUID id);

    @GetExchange("/customers/{customerId}/invoices")
    List<InvoiceView> invoicesOf(@PathVariable("customerId") UUID customerId);

    /** Books an entered invoice, its output VAT on the configured account. */
    @PostExchange("/invoices/{id}/post")
    InvoiceView postInvoice(@PathVariable("id") UUID id);

    /** Receives (some of) what a posted invoice is owed, into {@code account}. */
    @PostExchange(url = "/invoices/{id}/payments", contentType = "application/json")
    InvoicePayment receivePayment(@PathVariable("id") UUID id, @Valid @RequestBody PaymentRequest payment);

    @GetExchange("/invoices/{id}/payments")
    List<InvoicePayment> invoicePayments(@PathVariable("id") UUID id);

    @PostExchange(url = "/invoices/{id}/void", contentType = "application/json")
    InvoiceView voidInvoice(@PathVariable("id") UUID id, @Valid @RequestBody VoidRequest request);

    /**
     * @param agentId the sales agent who sold it, earning commission on it; none when null
     * @param dueDate when it is due; from the customer's terms when null
     * @param post    posts it as it is entered
     */
    record NewInvoice(@NotNull UUID customerId, UUID agentId, @NotBlank String number, @NotNull LocalDate date, LocalDate dueDate,
                      @NotEmpty @Valid List<SaleLine> sales, boolean post) {
    }

    /**
     * @param account    the income account; for a principal's sale, the commission income account
     * @param price      before VAT
     * @param vatPercent the output VAT charged on it, e.g. 12; none when null (always none on a principal's sale)
     * @param agency     sold on a principal's behalf; the business's own sale when null
     */
    record SaleLine(@NotBlank String description, @NotBlank String account, @NotNull @Positive BigDecimal price,
                    BigDecimal vatPercent, @Valid Agency agency) {
    }

    /**
     * @param commissionPercent the business's commission, in percent of the price
     * @param dueToPrincipal    the liability account the principal's share is kept on, e.g. 22900
     */
    record Agency(@NotNull UUID principalId, @NotNull BigDecimal commissionPercent, @NotBlank String dueToPrincipal) {
    }

    /** @param income the business's income from it: its price, or its commission on a principal's sale */
    record Sale(UUID id, String description, String account, BigDecimal price, BigDecimal vatPercent, Agency agency,
                BigDecimal income, BigDecimal dueToPrincipal, BigDecimal vat, BigDecimal gross) {
    }

    /** A payment as its invoice keeps it. */
    record Received(int number, LocalDate date, BigDecimal amount, String paidInto) {
    }

    /**
     * @param salesTotal what was sold, before VAT
     * @param income     the business's own income from it
     */
    record InvoiceView(UUID id, UUID chartId, UUID customerId, UUID agentId, String number, LocalDate date, LocalDate dueDate,
                       String receivableAccount, List<Sale> sales, BigDecimal salesTotal, BigDecimal income, BigDecimal vat,
                       BigDecimal total, BigDecimal paid, BigDecimal balance, DocumentStatus status, String voidReason,
                       List<Received> payments, long version) {
    }

    record InvoicePayment(UUID id, UUID invoiceId, UUID customerId, String invoiceNumber, int number, LocalDate date,
                          BigDecimal amount, String paidInto, String receivableAccount) {
    }
}
