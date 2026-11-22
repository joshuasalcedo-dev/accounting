package io.joshuasalcedo.accounting.application;

import io.joshuasalcedo.accounting.domain.DomainEvent;
import io.joshuasalcedo.accounting.domain.contact.vendor.Vendor;
import io.joshuasalcedo.accounting.domain.contact.vendor.VendorId;
import io.joshuasalcedo.accounting.domain.core.account.AccountId;
import io.joshuasalcedo.accounting.domain.liability.bill.Bill;
import io.joshuasalcedo.accounting.domain.liability.bill.BillEvent;
import io.joshuasalcedo.accounting.domain.liability.bill.BillId;
import io.joshuasalcedo.accounting.domain.liability.bill.Expense;
import io.joshuasalcedo.accounting.domain.liability.payment.Payment;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Bills from vendors: entered, posted, paid, voided. When each happens is the application's choice: post right away
 * ({@link #record}), after an approval ({@link #enter} then {@link #post}), or on its own schedule.
 * <p>
 * Each is one transaction, with what follows from it: the vendor keeps track of the bill, a posted bill is booked
 * (its expenses and input VAT owed to the vendor), a payment is kept and booked (owed no more, paid from the account
 * given), a voided bill's booking is reversed. The bill's events are published once it all commits.
 */
public final class BillService extends BusinessUseCase {

    public BillService(AccountingPorts ports, BusinessPorts business, AccountingService accounting) {
        super(ports, business, accounting);
    }

    /**
     * Enters a vendor's bill: owed, not in the books yet.
     *
     * @param dueDate as printed on the bill; null for the vendor's terms
     */
    public Bill enter(VendorId vendor, String number, LocalDate billDate, LocalDate dueDate, List<Expense> expenses) {
        return change(events -> {
            Bill bill = newBill(vendor, number, billDate, dueDate, expenses);
            save(bill, events);
            return bill;
        });
    }

    /** Posts an entered bill: its expenses and input VAT (on the configured input VAT account) booked as owed. */
    public Bill post(BillId id) {
        return post(id, business.taxes().inputVat());
    }

    /** Posts an entered bill, its input VAT on {@code inputVatAccount}. */
    public Bill post(BillId id, AccountId inputVatAccount) {
        return change(events -> {
            Bill bill = bill(id);
            bill.post(inputVatAccount);
            save(bill, events);
            return bill;
        });
    }

    /** Enters and posts a bill in one go, for an application that books bills as they come. */
    public Bill record(VendorId vendor, String number, LocalDate billDate, LocalDate dueDate, List<Expense> expenses) {
        return change(events -> {
            Bill bill = newBill(vendor, number, billDate, dueDate, expenses);
            bill.post(business.taxes().inputVat());
            save(bill, events);
            return bill;
        });
    }

    /** Pays a posted bill, in full or in part, from {@code paidFrom} (a bank or cash account). */
    public Payment pay(BillId id, LocalDate date, BigDecimal amount, AccountId paidFrom) {
        return change(events -> {
            Bill bill = bill(id);
            bill.pay(date, amount, paidFrom);
            return save(bill, events).orElseThrow();
        });
    }

    /** Voids a bill nothing was paid on; if it was posted, its booking is reversed as of {@code date}. */
    public Bill voidBill(BillId id, LocalDate date, String reason) {
        Objects.requireNonNull(date, "date");
        return change(events -> {
            Bill bill = bill(id);
            bill.voidBill(reason);
            save(bill, events);
            unbook(bill.chartId(), bill.postingKey(), date, "Bill " + bill.number() + " voided: " + reason);
            return bill;
        });
    }

    // ---------- reading ----------

    public Optional<Bill> find(BillId id) {
        return business.bills().findById(id);
    }

    public List<Bill> billsOf(VendorId vendor) {
        return business.bills().findByVendor(vendor);
    }

    public List<Payment> paymentsOf(BillId bill) {
        return business.billPayments().findByBill(bill);
    }

    // ---------- what follows ----------

    private Bill newBill(VendorId vendorId, String number, LocalDate billDate, LocalDate dueDate, List<Expense> expenses) {
        Vendor vendor = business.vendors().findById(vendorId).orElseThrow(() -> notFound("vendor", vendorId));
        return dueDate == null ? Bill.enter(vendor, number, billDate, expenses) : Bill.enter(vendor, number, billDate, dueDate, expenses);
    }

    /** Saves the bill and does what its events call for; the payment it made, if any. */
    private Optional<Payment> save(Bill bill, List<DomainEvent> events) {
        business.bills().save(bill);
        Optional<Payment> made = Optional.empty();
        for (BillEvent event : bill.pullEvents()) {
            Vendor vendor = business.vendors().findById(event.vendorId()).orElseThrow(() -> notFound("vendor", event.vendorId()));
            vendor.on(event);
            business.vendors().save(vendor);
            switch (event) {
                case BillEvent.BillPosted posted -> book(bill.chartId(), posted.posting());
                case BillEvent.PaymentMade paid -> {
                    Payment payment = Payment.of(paid);
                    business.billPayments().save(payment);
                    book(bill.chartId(), payment.posting());
                    made = Optional.of(payment);
                }
                default -> {
                }
            }
            events.add(event);
        }
        return made;
    }

    private Bill bill(BillId id) {
        return business.bills().findById(id).orElseThrow(() -> notFound("bill", id));
    }
}
