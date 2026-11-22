package io.joshuasalcedo.accounting.domain.liability.bill;

import io.joshuasalcedo.accounting.domain.Side;
import io.joshuasalcedo.accounting.domain.contact.vendor.Vendor;
import io.joshuasalcedo.accounting.domain.core.account.AccountId;
import io.joshuasalcedo.accounting.domain.core.account.ChartOfAccountsId;
import io.joshuasalcedo.accounting.domain.core.journal.Posting;
import io.joshuasalcedo.accounting.domain.liability.payment.Payment;
import io.joshuasalcedo.accounting.domain.liability.tax.VatRate;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** A vendor's bill: its expenses, what it books, its payments, and the vendor keeping track. */
class BillTest {

    static final ChartOfAccountsId BOOKS = ChartOfAccountsId.newId();
    static final AccountId PAYABLE = new AccountId("20000");
    static final AccountId SUPPLIES = new AccountId("60100");
    static final AccountId INVENTORY = new AccountId("12000");
    static final AccountId INPUT_VAT = new AccountId("11500");
    static final AccountId BANK = new AccountId("10100");
    static final LocalDate MAY_1 = LocalDate.of(2026, 5, 1);

    final Vendor supplier = Vendor.create(BOOKS, "Ace Hardware", 30, PAYABLE, SUPPLIES, true);

    Bill officeAndStock() {
        return Bill.enter(supplier, "SI-0042", MAY_1, List.of(
                Expense.withVat("Printer paper", SUPPLIES, new BigDecimal("1000.00"), VatRate.of("12")),
                Expense.withVat("Door hinges for resale", INVENTORY, new BigDecimal("5000.00"), VatRate.of("12"))));
    }

    @Test
    void aBillIsOwedForItsExpensesAndTheirVatDueAfterTheVendorsTerms() {
        Bill bill = officeAndStock();

        assertThat(bill.net()).isEqualByComparingTo("6000.00");
        assertThat(bill.vat()).isEqualByComparingTo("720.00");
        assertThat(bill.total()).isEqualByComparingTo("6720.00");
        assertThat(bill.dueDate()).isEqualTo(LocalDate.of(2026, 5, 31));
        assertThat(bill.status()).isEqualTo(Bill.Status.ENTERED);
        assertThat(bill.balance()).as("owed, though not in the books yet").isEqualByComparingTo("6720.00");
    }

    @Test
    void postingBooksEachExpenseItsInputVatAndTheTotalOwedToTheVendor() {
        Bill bill = officeAndStock();

        Posting posting = bill.post(INPUT_VAT);

        assertThat(posting.key()).isEqualTo("bill-" + bill.id().value());
        assertThat(posting.description()).isEqualTo("Bill SI-0042");
        assertThat(posting.reference()).as("vendors may number alike").isNull();
        assertThat(posting.lines()).containsExactly(
                Posting.Line.debit(SUPPLIES, new BigDecimal("1000.00")),
                Posting.Line.debit(INVENTORY, new BigDecimal("5000.00")),
                Posting.Line.debit(INPUT_VAT, new BigDecimal("720.00")),
                Posting.Line.credit(PAYABLE, new BigDecimal("6720.00")));
        assertThat(posting.total(Side.DEBIT)).isEqualByComparingTo(posting.total(Side.CREDIT));
        assertThat(bill.status()).isEqualTo(Bill.Status.POSTED);
        assertThat(bill.pullEvents()).extracting(e -> e.getClass().getSimpleName()).containsExactly("BillEntered", "BillPosted");
        assertThatThrownBy(() -> bill.post(INPUT_VAT)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void aPaymentRecordsWhatWasPaidAndSaysWhatToBook() {
        Bill bill = officeAndStock();
        bill.post(INPUT_VAT);
        bill.pullEvents();

        bill.pay(LocalDate.of(2026, 5, 15), new BigDecimal("2000.00"), BANK);
        BillEvent.PaymentMade first = (BillEvent.PaymentMade) bill.pullEvents().getFirst();

        assertThat(bill.status()).isEqualTo(Bill.Status.PARTLY_PAID);
        assertThat(first.balance()).isEqualByComparingTo("4720.00");
        Payment payment = Payment.of(first);
        assertThat(payment.postingKey()).isEqualTo(bill.paymentKey(1));
        assertThat(payment.posting().lines()).containsExactly(
                Posting.Line.debit(PAYABLE, new BigDecimal("2000.00")), Posting.Line.credit(BANK, new BigDecimal("2000.00")));

        assertThatThrownBy(() -> bill.pay(LocalDate.of(2026, 5, 20), new BigDecimal("4720.01"), BANK))
                .as("not more than is still owed").isInstanceOf(IllegalArgumentException.class);
        bill.pay(LocalDate.of(2026, 5, 20), new BigDecimal("4720.00"), BANK);
        assertThat(bill.status()).isEqualTo(Bill.Status.PAID);
        assertThat(bill.balance()).isZero();
        assertThatThrownBy(() -> bill.voidBill("entered twice")).as("paid: the payments come first").isInstanceOf(IllegalStateException.class);
    }

    @Test
    void theVendorKeepsTrackOfTheirBillsAndWhatIsOwedFollows() {
        Bill bill = officeAndStock();
        bill.post(INPUT_VAT);
        Bill other = Bill.enter(supplier, "SI-0043", MAY_1, List.of(Expense.of("Delivery", SUPPLIES, new BigDecimal("500.00"))));

        bill.pullEvents().forEach(supplier::on);
        other.pullEvents().forEach(supplier::on);

        assertThat(supplier.bills()).hasSize(2);
        assertThat(supplier.owed()).as("only what is posted is owed in the books").isEqualByComparingTo("6720.00");
        assertThat(supplier.overdue(LocalDate.of(2026, 6, 1))).isEqualByComparingTo("6720.00");

        bill.pay(LocalDate.of(2026, 5, 15), new BigDecimal("6720.00"), BANK);
        bill.pullEvents().forEach(supplier::on);
        assertThat(supplier.owed()).isZero();
        assertThat(supplier.bill(bill.id()).orElseThrow().status()).isEqualTo(Bill.Status.PAID);

        Vendor stranger = Vendor.create(BOOKS, "Someone else", 0, PAYABLE, null, false);
        Bill strangers = Bill.enter(stranger, "X-1", MAY_1, List.of(Expense.of("Thing", SUPPLIES, BigDecimal.TEN)));
        assertThatThrownBy(() -> supplier.on(strangers.pullEvents().getFirst())).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void onlyAVatRegisteredVendorsBillCarriesInputVat() {
        Vendor small = Vendor.create(BOOKS, "Corner store", 0, PAYABLE, SUPPLIES, false);

        assertThatThrownBy(() -> Bill.enter(small, "OR-7", MAY_1,
                                            List.of(Expense.withVat("Snacks", SUPPLIES, BigDecimal.TEN, VatRate.of("12")))))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("not VAT-registered");
    }

    @Test
    void anEnteredBillIsVoidedWithoutATraceAPostedOneIsReversed() {
        Bill entered = officeAndStock();
        Bill posted = officeAndStock();
        posted.post(INPUT_VAT);
        entered.pullEvents();
        posted.pullEvents();

        entered.voidBill("entered twice");
        posted.voidBill("wrong vendor");

        assertThat(((BillEvent.BillVoided) entered.pullEvents().getFirst()).wasPosted()).isFalse();
        assertThat(((BillEvent.BillVoided) posted.pullEvents().getFirst()).wasPosted()).isTrue();
        assertThat(posted.balance()).isZero();
    }

    @Test
    void aBillComesBackFromStorageAsItWas() {
        Bill bill = officeAndStock();
        bill.post(INPUT_VAT);
        bill.pay(LocalDate.of(2026, 5, 15), new BigDecimal("100.00"), BANK);

        Bill back = Bill.restore(bill.snapshot());

        assertThat(back.snapshot()).isEqualTo(bill.snapshot());
        assertThat(back.balance()).isEqualByComparingTo("6620.00");
        Vendor vendorBack = Vendor.restore(supplier.snapshot());
        assertThat(vendorBack.snapshot()).isEqualTo(supplier.snapshot());
    }
}
