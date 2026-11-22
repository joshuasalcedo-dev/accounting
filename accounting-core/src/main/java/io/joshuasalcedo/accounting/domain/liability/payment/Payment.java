package io.joshuasalcedo.accounting.domain.liability.payment;

import io.joshuasalcedo.accounting.domain.contact.vendor.VendorId;
import io.joshuasalcedo.accounting.domain.core.Tag;
import io.joshuasalcedo.accounting.domain.core.account.AccountId;
import io.joshuasalcedo.accounting.domain.core.account.ChartOfAccountsId;
import io.joshuasalcedo.accounting.domain.core.journal.Posting;
import io.joshuasalcedo.accounting.domain.liability.bill.BillEvent;
import io.joshuasalcedo.accounting.domain.liability.bill.BillId;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;

/**
 * Money paid to a vendor on one of their bills. The bill says it happened ({@link BillEvent.PaymentMade}); the payment
 * is what is kept: made from that event, never changed. It books what was owed on the payable account as paid from the
 * account the money left.
 */
public final class Payment {

    private final PaymentId id;
    private final ChartOfAccountsId chartId;
    private final BillId bill;
    private final VendorId vendor;
    private final String billNumber;
    private final int number;
    private final LocalDate date;
    private final BigDecimal amount;
    private final AccountId paidFrom;
    private final AccountId payableAccount;

    private Payment(PaymentId id, ChartOfAccountsId chartId, BillId bill, VendorId vendor, String billNumber, int number,
                    LocalDate date, BigDecimal amount, AccountId paidFrom, AccountId payableAccount) {
        this.id = Objects.requireNonNull(id, "id");
        this.chartId = Objects.requireNonNull(chartId, "chartId");
        this.bill = Objects.requireNonNull(bill, "bill");
        this.vendor = Objects.requireNonNull(vendor, "vendor");
        this.billNumber = Objects.requireNonNull(billNumber, "billNumber");
        if (number < 1) {
            throw new IllegalArgumentException("Payments on a bill are numbered from 1");
        }
        this.number = number;
        this.date = Objects.requireNonNull(date, "date");
        this.amount = Objects.requireNonNull(amount, "amount");
        if (amount.signum() <= 0) {
            throw new IllegalArgumentException("A payment's amount must be positive: " + amount);
        }
        this.paidFrom = Objects.requireNonNull(paidFrom, "paidFrom");
        this.payableAccount = Objects.requireNonNull(payableAccount, "payableAccount");
    }

    /** The payment a bill says was made. */
    public static Payment of(BillEvent.PaymentMade made) {
        return new Payment(PaymentId.newId(), made.chartId(), made.id(), made.vendorId(), made.number(), made.payment(), made.date(),
                           made.amount(), made.paidFrom(), made.payableAccount());
    }

    /** The key it is recorded under: the same as its bill's {@code paymentKey}, so it is never booked twice. */
    public String postingKey() {
        return "bill-" + bill.value() + "-payment-" + number;
    }

    /** What it books: Dr the payable account (owed no more), Cr the account paid from. */
    public Posting posting() {
        return new Posting(postingKey(), date, "Payment " + number + " of bill " + billNumber, billNumber,
                           List.of(Posting.Line.debit(payableAccount, amount), Posting.Line.credit(paidFrom, amount)),
                           List.of(Tag.of("vendor", vendor.value().toString()), Tag.of("bill", bill.value().toString())));
    }

    public PaymentId id() { return id; }
    public ChartOfAccountsId chartId() { return chartId; }
    public BillId bill() { return bill; }
    public VendorId vendor() { return vendor; }
    public String billNumber() { return billNumber; }
    /** Its number on its bill, from 1. */
    public int number() { return number; }
    public LocalDate date() { return date; }
    public BigDecimal amount() { return amount; }
    public AccountId paidFrom() { return paidFrom; }
    public AccountId payableAccount() { return payableAccount; }

    public record Snapshot(PaymentId id, ChartOfAccountsId chartId, BillId bill, VendorId vendor, String billNumber, int number,
                           LocalDate date, BigDecimal amount, AccountId paidFrom, AccountId payableAccount) {
    }

    public Snapshot snapshot() {
        return new Snapshot(id, chartId, bill, vendor, billNumber, number, date, amount, paidFrom, payableAccount);
    }

    public static Payment restore(Snapshot s) {
        return new Payment(s.id(), s.chartId(), s.bill(), s.vendor(), s.billNumber(), s.number(), s.date(), s.amount(), s.paidFrom(),
                           s.payableAccount());
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof Payment p && p.id.equals(id);
    }

    @Override
    public int hashCode() {
        return id.hashCode();
    }
}
