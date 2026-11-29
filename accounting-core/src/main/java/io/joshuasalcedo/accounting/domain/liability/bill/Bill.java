package io.joshuasalcedo.accounting.domain.liability.bill;

import io.joshuasalcedo.accounting.domain.Aggregate;
import io.joshuasalcedo.accounting.domain.DomainClock;
import io.joshuasalcedo.accounting.domain.core.Tag;
import io.joshuasalcedo.accounting.domain.core.account.AccountId;
import io.joshuasalcedo.accounting.domain.core.account.ChartOfAccountsId;
import io.joshuasalcedo.accounting.domain.core.journal.Posting;
import io.joshuasalcedo.accounting.domain.contact.vendor.Vendor;
import io.joshuasalcedo.accounting.domain.contact.vendor.VendorId;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * A vendor's bill: what the business owes them for what it bought, and its life until it is paid.
 * <p>
 * Its {@link Expense}s are what happened, written once with it. The bill is what goes on: it is entered (owed, not in
 * the books yet), posted (its expenses and input VAT booked as owed to the vendor), paid in one or more payments, or
 * voided. Each step raises an event that says what is to be booked ({@link BillEvent}); the library's services book
 * it in the same transaction, so a bill and its entries are saved together or not at all. When to post is the
 * application's choice: right away, after an approval, or on its own schedule.
 */
public final class Bill extends Aggregate<BillId, BillEvent> {

    /** Where a bill is in its life. */
    public enum Status {
        /** Owed, but not in the books yet: it may still be voided without a trace in them. */
        ENTERED,
        /** In the books, nothing paid yet. */
        POSTED,
        /** In the books, partly paid. */
        PARTLY_PAID,
        /** Paid in full. */
        PAID,
        /** Voided: no longer owed; if it was posted, its posting is reversed. */
        VOIDED
    }

    /** A payment made on this bill. */
    public record Paid(int number, LocalDate date, BigDecimal amount, AccountId paidFrom) {
    }

    private final ChartOfAccountsId chartId;
    private final VendorId vendorId;
    private final String number;
    private final LocalDate billDate;
    private final LocalDate dueDate;
    private final AccountId payableAccount;
    private final List<Expense> expenses;
    private final List<Paid> payments = new ArrayList<>();
    private Status status = Status.ENTERED;
    private String voidReason; // null unless voided

    private Bill(BillId id, ChartOfAccountsId chartId, VendorId vendorId, String number, LocalDate billDate, LocalDate dueDate,
                 AccountId payableAccount, List<Expense> expenses) {
        super(id);
        this.chartId = Objects.requireNonNull(chartId, "chartId");
        this.vendorId = Objects.requireNonNull(vendorId, "vendorId");
        Objects.requireNonNull(number, "number");
        if (number.isBlank()) {
            throw new IllegalArgumentException("A bill needs the vendor's number for it");
        }
        this.number = number.strip();
        this.billDate = Objects.requireNonNull(billDate, "billDate");
        this.dueDate = Objects.requireNonNull(dueDate, "dueDate");
        if (dueDate.isBefore(billDate)) {
            throw new IllegalArgumentException("A bill cannot fall due before its date");
        }
        this.payableAccount = Objects.requireNonNull(payableAccount, "payableAccount");
        this.expenses = List.copyOf(Objects.requireNonNull(expenses, "expenses"));
        if (this.expenses.isEmpty()) {
            throw new IllegalArgumentException("A bill records at least one expense");
        }
    }

    /**
     * A bill entered from a vendor: owed on the vendor's payable account, due after the vendor's terms. Input VAT only
     * when the vendor is VAT-registered (only then can it be claimed).
     *
     * @param number the vendor's number for the bill
     */
    public static Bill enter(Vendor vendor, String number, LocalDate billDate, List<Expense> expenses) {
        return enter(vendor, number, billDate, billDate.plusDays(vendor.termsDays()), expenses);
    }

    /** A bill entered with its own due date, e.g. as printed on it. */
    public static Bill enter(Vendor vendor, String number, LocalDate billDate, LocalDate dueDate, List<Expense> expenses) {
        Objects.requireNonNull(vendor, "vendor");
        if (!vendor.vatRegistered() && expenses.stream().anyMatch(e -> e.vatRate().isPresent())) {
            throw new IllegalArgumentException(vendor.name() + " is not VAT-registered: their bills carry no input VAT");
        }
        Bill bill = new Bill(BillId.newId(), vendor.chartId(), vendor.id(), number, billDate, dueDate, vendor.payableAccount(),
                             expenses);
        bill.recordEvent(new BillEvent.BillEntered(bill.id(), bill.chartId, bill.vendorId, bill.snapshot(), DomainClock.now()));
        return bill;
    }

    // ---------- its life ----------

    /**
     * Posts it: what is to be booked is the bill's {@link #posting}, raised in {@link BillEvent.BillPosted}.
     *
     * @param inputVatAccount where its input VAT goes (an asset: claimable); may be null when it has none
     */
    public Posting post(AccountId inputVatAccount) {
        requireStatus("be posted", Status.ENTERED);
        Posting posting = posting(inputVatAccount);
        status = Status.POSTED;
        recordEvent(new BillEvent.BillPosted(id(), chartId, vendorId, number, total(), posting, DomainClock.now()));
        return posting;
    }

    /**
     * Records a payment on it, in full or in part: {@link BillEvent.PaymentMade} says what is to be recorded and booked.
     * Refused for more than is still owed.
     */
    public Paid pay(LocalDate date, BigDecimal amount, AccountId paidFrom) {
        requireStatus("be paid", Status.POSTED, Status.PARTLY_PAID);
        Objects.requireNonNull(date, "date");
        Objects.requireNonNull(paidFrom, "paidFrom");
        Objects.requireNonNull(amount, "amount");
        if (amount.signum() <= 0) {
            throw new IllegalArgumentException("A payment's amount must be positive: " + amount);
        }
        if (amount.compareTo(balance()) > 0) {
            throw new IllegalArgumentException("Bill " + number + " has " + balance() + " left to pay, not " + amount);
        }
        if (date.isBefore(billDate)) {
            throw new IllegalArgumentException("A bill cannot be paid before its date");
        }
        Paid paid = new Paid(payments.size() + 1, date, amount, paidFrom);
        payments.add(paid);
        status = balance().signum() == 0 ? Status.PAID : Status.PARTLY_PAID;
        recordEvent(new BillEvent.PaymentMade(id(), chartId, vendorId, number, paid.number(), date, amount, paidFrom, payableAccount,
                                           balance(), DomainClock.now()));
        return paid;
    }

    /** Voids it: no longer owed. Refused once anything was paid on it (the payments are dealt with first). */
    public void voidBill(String reason) {
        requireStatus("be voided", Status.ENTERED, Status.POSTED);
        Objects.requireNonNull(reason, "reason");
        if (reason.isBlank()) {
            throw new IllegalArgumentException("Say why the bill is voided");
        }
        boolean wasPosted = status == Status.POSTED;
        status = Status.VOIDED;
        voidReason = reason.strip();
        recordEvent(new BillEvent.BillVoided(id(), chartId, vendorId, number, wasPosted, voidReason, DomainClock.now()));
    }

    // ---------- what it books ----------

    /** The key its posting is recorded under in the books: the same for this bill every time. */
    public String postingKey() {
        return "bill-" + id().value();
    }

    /**
     * What posting it books: each expense on its account (the net), the input VAT on {@code inputVatAccount}, and the
     * total owed on the vendor's payable account. Tagged with the vendor and the bill. The vendor's number is in its
     * description, not its reference: two vendors may number their bills alike, and a reference is the books' own.
     */
    public Posting posting(AccountId inputVatAccount) {
        List<Posting.Line> lines = new ArrayList<>();
        expenses.forEach(e -> lines.add(Posting.Line.debit(e.account(), e.net())));
        BigDecimal vat = vat();
        if (vat.signum() > 0) {
            lines.add(Posting.Line.debit(Objects.requireNonNull(inputVatAccount, "this bill has input VAT: give its account"), vat));
        }
        lines.add(Posting.Line.credit(payableAccount, total()));
        return new Posting(postingKey(), billDate, "Bill " + number, null, lines, tags());
    }

    /** The key a payment on it is recorded under: the same for that payment every time. */
    public String paymentKey(int payment) {
        return postingKey() + "-payment-" + payment;
    }

    /** The tags its postings carry: the vendor and the bill. */
    public List<Tag> tags() {
        return List.of(Tag.of("vendor", vendorId.value().toString()), Tag.of("bill", id().value().toString()));
    }

    // ---------- reading ----------

    public BigDecimal net() {
        return expenses.stream().map(Expense::net).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    public BigDecimal vat() {
        return expenses.stream().map(Expense::vat).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    /** What it is for in all: net plus VAT. */
    public BigDecimal total() {
        return net().add(vat());
    }

    public BigDecimal paid() {
        return payments.stream().map(Paid::amount).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    /** What is still owed on it; zero once paid or voided. */
    public BigDecimal balance() {
        return status == Status.VOIDED ? BigDecimal.ZERO : total().subtract(paid());
    }

    /** True when something is still owed on it after its due date. */
    public boolean isOverdue(LocalDate asOf) {
        return (status == Status.POSTED || status == Status.PARTLY_PAID) && asOf.isAfter(dueDate);
    }

    public ChartOfAccountsId chartId() { return chartId; }
    public VendorId vendorId() { return vendorId; }
    public String number() { return number; }
    public LocalDate billDate() { return billDate; }
    public LocalDate dueDate() { return dueDate; }
    public AccountId payableAccount() { return payableAccount; }
    public List<Expense> expenses() { return expenses; }
    public List<Paid> payments() { return List.copyOf(payments); }
    public Status status() { return status; }
    public Optional<String> voidReason() { return Optional.ofNullable(voidReason); }

    private void requireStatus(String what, Status... allowed) {
        for (Status s : allowed) {
            if (status == s) {
                return;
            }
        }
        throw new IllegalStateException("Bill " + number + " is " + status.name().toLowerCase().replace('_', ' ') + ": it cannot " + what);
    }

    // ---------- storage ----------

    public record Snapshot(BillId id, ChartOfAccountsId chartId, VendorId vendorId, String number, LocalDate billDate,
                           LocalDate dueDate, AccountId payableAccount, List<Expense.Snapshot> expenses, List<Paid> payments,
                           Status status, String voidReason, long version) {
    }

    public Snapshot snapshot() {
        return new Snapshot(id(), chartId, vendorId, number, billDate, dueDate, payableAccount,
                            expenses.stream().map(Expense::snapshot).toList(), payments(), status,
                            voidReason, version());
    }

    public static Bill restore(Snapshot s) {
        Bill bill = new Bill(s.id(), s.chartId(), s.vendorId(), s.number(), s.billDate(), s.dueDate(), s.payableAccount(),
                             s.expenses().stream().map(Expense::restore).toList());
        bill.payments.addAll(s.payments());
        bill.status = s.status();
        bill.voidReason = s.voidReason();
        bill.restoreVersion(s.version());
        return bill;
    }
}
