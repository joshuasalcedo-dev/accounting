package io.joshuasalcedo.accounting.domain.contact.vendor;

import io.joshuasalcedo.accounting.domain.core.account.AccountId;
import io.joshuasalcedo.accounting.domain.core.account.ChartOfAccountsId;
import io.joshuasalcedo.accounting.domain.liability.bill.Bill;
import io.joshuasalcedo.accounting.domain.liability.bill.BillEvent;
import io.joshuasalcedo.accounting.domain.liability.bill.BillId;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Someone the business buys from: a supplier, a service provider, a subcontractor. A contact: who they are (their
 * terms, the payable account their bills are owed on, their usual expense account, whether they charge VAT), and what
 * happened with them, kept as it happens: each of their bills, by reference, in its latest state. What the business
 * owes them, and what is overdue, follows from those. Their bills raise the events; a vendor only keeps track
 * ({@link #on}).
 */
public final class Vendor {

    /**
     * One of the vendor's bills, as the vendor knows it: where it stands and what is still owed on it.
     *
     * @param balance what is still owed; zero until it is posted, once paid, or when voided
     */
    public record BillReference(BillId bill, String number, LocalDate date, LocalDate dueDate, BigDecimal total,
                                BigDecimal balance, Bill.Status status) {

        /** True when something is still owed on it after its due date. */
        public boolean isOverdue(LocalDate asOf) {
            return balance.signum() > 0 && asOf.isAfter(dueDate);
        }

        BillReference with(Bill.Status status, BigDecimal balance) {
            return new BillReference(bill, number, date, dueDate, total, balance, status);
        }
    }

    private final VendorId id;
    private final ChartOfAccountsId chartId;
    private String name;
    private int termsDays;
    private AccountId payableAccount;
    private AccountId defaultExpenseAccount; // null when the vendor has no usual account
    private boolean vatRegistered;
    private final Map<BillId, BillReference> bills = new LinkedHashMap<>();
    private long version;

    private Vendor(VendorId id, ChartOfAccountsId chartId, String name, int termsDays, AccountId payableAccount,
                   AccountId defaultExpenseAccount, boolean vatRegistered) {
        this.id = Objects.requireNonNull(id, "id");
        this.chartId = Objects.requireNonNull(chartId, "chartId");
        this.name = requireName(name);
        this.termsDays = requireTerms(termsDays);
        this.payableAccount = Objects.requireNonNull(payableAccount, "payableAccount");
        this.defaultExpenseAccount = defaultExpenseAccount;
        this.vatRegistered = vatRegistered;
    }

    /**
     * A new vendor in the books.
     *
     * @param termsDays             days after a bill's date that it falls due, e.g. 30
     * @param payableAccount        the accounts-payable account their bills are owed on
     * @param defaultExpenseAccount where their expenses usually go; null for none
     */
    public static Vendor create(ChartOfAccountsId chartId, String name, int termsDays, AccountId payableAccount,
                                AccountId defaultExpenseAccount, boolean vatRegistered) {
        return new Vendor(VendorId.newId(), chartId, name, termsDays, payableAccount, defaultExpenseAccount, vatRegistered);
    }

    // ---------- who they are ----------

    public void rename(String newName) {
        this.name = requireName(newName);
    }

    public void changeTerms(int termsDays) {
        this.termsDays = requireTerms(termsDays);
    }

    public void changeAccounts(AccountId payableAccount, AccountId defaultExpenseAccount) {
        this.payableAccount = Objects.requireNonNull(payableAccount, "payableAccount");
        this.defaultExpenseAccount = defaultExpenseAccount;
    }

    public void registerForVat(boolean vatRegistered) {
        this.vatRegistered = vatRegistered;
    }

    // ---------- what happened with them ----------

    /** Keeps track of one of their bills: entered, posted, paid, voided. An event of another vendor's bill is refused. */
    public void on(BillEvent event) {
        Objects.requireNonNull(event, "event");
        if (!event.vendorId().equals(id)) {
            throw new IllegalArgumentException("Bill " + event.id().value() + " is another vendor's");
        }
        switch (event) {
            case BillEvent.BillEntered e -> {
                Bill.Snapshot b = e.snapshot();
                BigDecimal total = b.expenses().stream().map(x -> io.joshuasalcedo.accounting.domain.liability.bill.Expense.restore(x).gross())
                        .reduce(BigDecimal.ZERO, BigDecimal::add);
                bills.putIfAbsent(e.id(), new BillReference(e.id(), b.number(), b.billDate(), b.dueDate(), total,
                                                            BigDecimal.ZERO, Bill.Status.ENTERED));
            }
            case BillEvent.BillPosted e -> update(e.id(), r -> r.with(Bill.Status.POSTED, r.total()));
            case BillEvent.PaymentMade e -> update(e.id(), r -> r.with(
                    e.balance().signum() == 0 ? Bill.Status.PAID : Bill.Status.PARTLY_PAID, e.balance()));
            case BillEvent.BillVoided e -> update(e.id(), r -> r.with(Bill.Status.VOIDED, BigDecimal.ZERO));
        }
    }

    private void update(BillId bill, java.util.function.UnaryOperator<BillReference> change) {
        BillReference known = bills.get(bill);
        if (known == null) {
            throw new IllegalStateException("Bill " + bill.value() + " was never entered for " + name);
        }
        bills.put(bill, change.apply(known));
    }

    // ---------- what follows ----------

    /** What the business owes them: what is still owed on their posted bills. */
    public BigDecimal owed() {
        return bills.values().stream().map(BillReference::balance).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    /** What is owed to them past its due date. */
    public BigDecimal overdue(LocalDate asOf) {
        return bills.values().stream().filter(b -> b.isOverdue(asOf)).map(BillReference::balance)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    /** Their bills with something still owed, oldest due first. */
    public List<BillReference> openBills() {
        return bills.values().stream().filter(b -> b.balance().signum() > 0)
                .sorted(java.util.Comparator.comparing(BillReference::dueDate)).toList();
    }

    /** All their bills, in the order entered. */
    public Collection<BillReference> bills() {
        return List.copyOf(bills.values());
    }

    public Optional<BillReference> bill(BillId bill) {
        return Optional.ofNullable(bills.get(bill));
    }

    public VendorId id() { return id; }
    public ChartOfAccountsId chartId() { return chartId; }
    public String name() { return name; }
    public int termsDays() { return termsDays; }
    public AccountId payableAccount() { return payableAccount; }
    public Optional<AccountId> defaultExpenseAccount() { return Optional.ofNullable(defaultExpenseAccount); }
    public boolean vatRegistered() { return vatRegistered; }
    /** The stored version it was loaded at; 0 if it was never stored. */
    public long version() { return version; }

    // ---------- storage ----------

    public record Snapshot(VendorId id, ChartOfAccountsId chartId, String name, int termsDays, AccountId payableAccount,
                           AccountId defaultExpenseAccount, boolean vatRegistered, List<BillReference> bills, long version) {
    }

    public Snapshot snapshot() {
        return new Snapshot(id, chartId, name, termsDays, payableAccount, defaultExpenseAccount, vatRegistered,
                            List.copyOf(bills.values()), version);
    }

    public static Vendor restore(Snapshot s) {
        Vendor v = new Vendor(s.id(), s.chartId(), s.name(), s.termsDays(), s.payableAccount(), s.defaultExpenseAccount(),
                              s.vatRegistered());
        s.bills().forEach(b -> v.bills.put(b.bill(), b));
        v.version = s.version();
        return v;
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof Vendor v && v.id.equals(id);
    }

    @Override
    public int hashCode() {
        return id.hashCode();
    }

    private static String requireName(String name) {
        Objects.requireNonNull(name, "name");
        if (name.isBlank()) {
            throw new IllegalArgumentException("A vendor needs a name");
        }
        return name.strip();
    }

    private static int requireTerms(int days) {
        if (days < 0) {
            throw new IllegalArgumentException("Payment terms are 0 or more days: " + days);
        }
        return days;
    }
}
