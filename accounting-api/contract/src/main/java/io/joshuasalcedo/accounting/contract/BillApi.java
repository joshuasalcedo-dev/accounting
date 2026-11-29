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
 * Bills: what vendors charge the business. Posting a bill books what was spent (its expenses, input VAT) and what is
 * owed; paying it books the money out; voiding it reverses what it booked.
 */
@HttpExchange(url = "/accounting", accept = "application/json")
public interface BillApi {

    /** Enters a bill; with {@code post}, posts it at once. */
    @PostExchange(url = "/bills", contentType = "application/json")
    BillView enterBill(@Valid @RequestBody NewBill bill);

    @GetExchange("/bills/{id}")
    BillView bill(@PathVariable("id") UUID id);

    @GetExchange("/vendors/{vendorId}/bills")
    List<BillView> billsOf(@PathVariable("vendorId") UUID vendorId);

    /** Books an entered bill, its input VAT on the configured account. */
    @PostExchange("/bills/{id}/post")
    BillView postBill(@PathVariable("id") UUID id);

    /** Pays (some of) a posted bill from {@code account}. */
    @PostExchange(url = "/bills/{id}/payments", contentType = "application/json")
    BillPayment payBill(@PathVariable("id") UUID id, @Valid @RequestBody PaymentRequest payment);

    @GetExchange("/bills/{id}/payments")
    List<BillPayment> billPayments(@PathVariable("id") UUID id);

    @PostExchange(url = "/bills/{id}/void", contentType = "application/json")
    BillView voidBill(@PathVariable("id") UUID id, @Valid @RequestBody VoidRequest request);

    /**
     * @param dueDate  when it is due; from the vendor's terms when null
     * @param expenses what was spent
     * @param post     posts it as it is entered
     */
    record NewBill(@NotNull UUID vendorId, @NotBlank String number, @NotNull LocalDate billDate, LocalDate dueDate,
                   @NotEmpty @Valid List<ExpenseLine> expenses, boolean post) {
    }

    /**
     * @param account    an expense account, or an asset one for what the business keeps (inventory, equipment)
     * @param net        before VAT
     * @param vatPercent the input VAT charged on it, e.g. 12; none when null
     */
    record ExpenseLine(@NotBlank String description, @NotBlank String account, @NotNull @Positive BigDecimal net,
                       BigDecimal vatPercent) {
    }

    record Expense(UUID id, String description, String account, BigDecimal net, BigDecimal vatPercent, BigDecimal vat,
                   BigDecimal gross) {
    }

    /** A payment as its bill keeps it. */
    record Paid(int number, LocalDate date, BigDecimal amount, String paidFrom) {
    }

    record BillView(UUID id, UUID chartId, UUID vendorId, String number, LocalDate billDate, LocalDate dueDate,
                    String payableAccount, List<Expense> expenses, BigDecimal net, BigDecimal vat, BigDecimal total,
                    BigDecimal paid, BigDecimal balance, DocumentStatus status, String voidReason, List<Paid> payments,
                    long version) {
    }

    record BillPayment(UUID id, UUID billId, UUID vendorId, String billNumber, int number, LocalDate date, BigDecimal amount,
                       String paidFrom, String payableAccount) {
    }
}
