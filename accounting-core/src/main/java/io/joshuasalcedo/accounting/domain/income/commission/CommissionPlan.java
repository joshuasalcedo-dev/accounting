package io.joshuasalcedo.accounting.domain.income.commission;

import io.joshuasalcedo.accounting.domain.contact.agent.AgentId;
import io.joshuasalcedo.accounting.domain.core.account.AccountId;
import io.joshuasalcedo.accounting.domain.income.invoice.InvoiceEvent;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Objects;
import java.util.Optional;

/**
 * How a sales agent earns: a percent of what they sell, and when they have earned it. Each application sets its own
 * agents' plans; the library applies them to the invoices' events.
 *
 * @param base            what the percent is of
 * @param percent         e.g. 3 for 3%
 * @param earnedOn        when the commission is earned
 * @param expenseAccount  where the commission is booked as an expense, e.g. "Sub-agent commissions"
 * @param payableAccount  where it is owed to the agent until paid, e.g. "Commissions payable"
 */
public record CommissionPlan(AgentId agent, Base base, BigDecimal percent, EarnedOn earnedOn, AccountId expenseAccount,
                             AccountId payableAccount) {

    /** What a commission is a percent of. */
    public enum Base {
        /** The price of the sale (before VAT): the whole sale, even what is a principal's. */
        SALE,
        /** The business's own income from the sale: its own sales, and its commission on a principal's. */
        INCOME
    }

    /** When a commission is earned. */
    public enum EarnedOn {
        /** When the invoice is posted: all of it at once (taken back if the invoice is voided). */
        INVOICE_POSTED,
        /** As the customer pays: each payment earns its share of the commission. */
        INVOICE_PAID
    }

    public CommissionPlan {
        Objects.requireNonNull(agent, "agent");
        Objects.requireNonNull(base, "base");
        Objects.requireNonNull(percent, "percent");
        Objects.requireNonNull(earnedOn, "earnedOn");
        Objects.requireNonNull(expenseAccount, "expenseAccount");
        Objects.requireNonNull(payableAccount, "payableAccount");
        if (percent.signum() < 0 || percent.compareTo(BigDecimal.valueOf(100)) > 0) {
            throw new IllegalArgumentException("A commission is 0 to 100 percent: " + percent);
        }
    }

    /**
     * What the agent earned from an invoice's event, when it earns anything: on posting (the whole commission) or on a
     * payment (its share, so the payments together earn exactly the whole commission).
     */
    public Optional<CommissionEarned> earned(InvoiceEvent event) {
        if (!agent.equals(event.agent())) {
            return Optional.empty();
        }
        return switch (event) {
            case InvoiceEvent.InvoicePosted p when earnedOn == EarnedOn.INVOICE_POSTED ->
                    earned("commission-" + agent.value() + "-invoice-" + p.id().value(), p, p.date(), commissionOn(p.sales(), p.income()));
            case InvoiceEvent.PaymentReceived p when earnedOn == EarnedOn.INVOICE_PAID -> {
                BigDecimal whole = commissionOn(p.sales(), p.income());
                BigDecimal before = shareOf(whole, p.paidBefore(), p.total());
                BigDecimal after = shareOf(whole, p.paidBefore().add(p.amount()), p.total());
                yield earned("commission-" + agent.value() + "-invoice-" + p.id().value() + "-payment-" + p.payment(), p, p.date(),
                             after.subtract(before));
            }
            default -> Optional.empty();
        };
    }

    /** The whole commission on a sale of this price and income. */
    public BigDecimal commissionOn(BigDecimal sales, BigDecimal income) {
        BigDecimal of = base == Base.SALE ? sales : income;
        return of.multiply(percent).divide(BigDecimal.valueOf(100), 2, RoundingMode.HALF_UP);
    }

    private static BigDecimal shareOf(BigDecimal whole, BigDecimal paid, BigDecimal total) {
        return total.signum() == 0 ? BigDecimal.ZERO : whole.multiply(paid).divide(total, 2, RoundingMode.HALF_UP);
    }

    private Optional<CommissionEarned> earned(String key, InvoiceEvent e, java.time.LocalDate date, BigDecimal amount) {
        if (amount.signum() <= 0) {
            return Optional.empty();
        }
        String number = switch (e) {
            case InvoiceEvent.InvoicePosted p -> p.number();
            case InvoiceEvent.PaymentReceived p -> p.number();
            default -> "";
        };
        return Optional.of(new CommissionEarned(key, e.chartId(), agent, e.id(), number, date, amount, false, expenseAccount,
                                                payableAccount));
    }
}
