package io.joshuasalcedo.accounting.test;

import io.joshuasalcedo.accounting.application.AccountingPorts;
import io.joshuasalcedo.accounting.application.AccountingService;
import io.joshuasalcedo.accounting.application.BillService;
import io.joshuasalcedo.accounting.application.BusinessPorts;
import io.joshuasalcedo.accounting.application.ContactService;
import io.joshuasalcedo.accounting.application.InvoiceService;
import io.joshuasalcedo.accounting.application.ReportingService;
import io.joshuasalcedo.accounting.application.SettlementService;
import io.joshuasalcedo.accounting.application.dto.BusinessSetup;
import io.joshuasalcedo.accounting.application.dto.TaxAccounts;
import io.joshuasalcedo.accounting.domain.DomainEvent;
import io.joshuasalcedo.accounting.domain.contact.agent.Agent;
import io.joshuasalcedo.accounting.domain.contact.customer.Customer;
import io.joshuasalcedo.accounting.domain.contact.principal.Principal;
import io.joshuasalcedo.accounting.domain.contact.vendor.Vendor;
import io.joshuasalcedo.accounting.domain.core.account.AccountId;
import io.joshuasalcedo.accounting.domain.core.account.ChartOfAccountsId;
import io.joshuasalcedo.accounting.domain.income.commission.CommissionPlan;
import io.joshuasalcedo.accounting.domain.income.invoice.Invoice;
import io.joshuasalcedo.accounting.domain.income.invoice.InvoiceEvent;
import io.joshuasalcedo.accounting.domain.income.invoice.Sale;
import io.joshuasalcedo.accounting.domain.liability.bill.Bill;
import io.joshuasalcedo.accounting.domain.liability.bill.BillEvent;
import io.joshuasalcedo.accounting.domain.liability.bill.Expense;
import io.joshuasalcedo.accounting.domain.liability.tax.VatRate;
import io.joshuasalcedo.accounting.infrastructure.AccountingStorage;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

import static io.joshuasalcedo.accounting.domain.core.money.FiatCurrency.PHP;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Bills, invoices and selling for principals through the services an application calls: each change books what follows
 * from it, in one transaction, and its events are published once it commits. The books are the commission-agency
 * starter chart's, on H2, the business side kept by the generated JDBC repositories.
 */
class BusinessServicesTest {

    static final ChartOfAccountsId BOOKS = new ChartOfAccountsId(UUID.fromString("00000000-0000-4000-8000-0000000000bb"));
    static final LocalDate JUNE_1 = LocalDate.of(2026, 6, 1);
    static final AccountId CASH = new AccountId("10100");
    static final AccountId TRUST = new AccountId("10500");
    static final AccountId RECEIVABLE = new AccountId("11000");
    static final AccountId INPUT_VAT = new AccountId("12300");
    static final AccountId PAYABLE = new AccountId("20000");
    static final AccountId OUTPUT_VAT = new AccountId("22200");
    static final AccountId COMMISSIONS_PAYABLE = new AccountId("22700");
    static final AccountId DUE_TO_PRINCIPALS = new AccountId("22900");
    static final AccountId COMMISSION_INCOME = new AccountId("40300");
    static final AccountId SUB_AGENT_COMMISSIONS = new AccountId("50100");
    static final AccountId SUPPLIES = new AccountId("61100");

    final List<DomainEvent> published = new CopyOnWriteArrayList<>();
    AccountingService accounting;
    ReportingService reporting;
    ContactService contacts;
    BillService bills;
    InvoiceService invoices;
    SettlementService settlements;

    @BeforeEach
    void setUp() {
        AccountingStorage.Storage storage = AccountingStorage.builder()
                .url("jdbc:h2:mem:business-" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1", "sa", "")
                .publisher(published::add)
                .taxes(new TaxAccounts(INPUT_VAT, OUTPUT_VAT))
                .open();
        AccountingPorts ports = storage.accounting();
        BusinessPorts business = storage.business();
        accounting = new AccountingService(ports);
        reporting = new ReportingService(ports);
        contacts = new ContactService(ports, business, accounting);
        bills = new BillService(ports, business, accounting);
        invoices = new InvoiceService(ports, business, accounting);
        settlements = new SettlementService(ports, business, accounting);
        accounting.setUpBooks(new BusinessSetup(BOOKS, PHP, "commission-agency", Set.of()));
        accounting.recordOpeningBalances(BOOKS, JUNE_1.minusDays(1), Map.of(CASH, new BigDecimal("50000.00")));
        published.clear();
    }

    @AfterEach
    void tearDown() {
        accounting.close();
    }

    BigDecimal balance(AccountId account) {
        return reporting.balance(BOOKS, account, JUNE_1.plusYears(1));
    }

    @Test
    void aBillIsBookedAsItIsPostedAndPaidAndItsVendorKeepsTrack() {
        Vendor ace = contacts.addVendor(BOOKS, "Ace Hardware", 30, PAYABLE, SUPPLIES, true);

        Bill bill = bills.record(ace.id(), "SI-0042", JUNE_1, null,
                                 List.of(Expense.withVat("Office supplies", SUPPLIES, new BigDecimal("1000.00"), VatRate.of("12"))));

        assertThat(balance(SUPPLIES)).isEqualByComparingTo("1000.00");
        assertThat(balance(INPUT_VAT)).isEqualByComparingTo("120.00");
        assertThat(balance(PAYABLE)).isEqualByComparingTo("1120.00");

        bills.pay(bill.id(), JUNE_1.plusDays(10), new BigDecimal("1120.00"), CASH);

        assertThat(balance(PAYABLE)).isZero();
        assertThat(balance(CASH)).isEqualByComparingTo("48880.00");
        assertThat(contacts.vendor(ace.id()).orElseThrow().owed()).isZero();
        assertThat(bills.find(bill.id()).orElseThrow().status()).isEqualTo(Bill.Status.PAID);
        assertThat(bills.paymentsOf(bill.id())).hasSize(1);
        assertThat(published).extracting(e -> e.getClass().getSimpleName())
                .contains("BillEntered", "BillPosted", "PaymentMade");
    }

    @Test
    void sellingForAPrincipalBooksTheCommissionAsIncomeAndTheRestAsOwedToThemUntilRemitted() {
        Customer juan = contacts.addCustomer(BOOKS, "Juan dela Cruz", 15, RECEIVABLE);
        Principal acme = contacts.addPrincipal(BOOKS, "Acme Appliances", DUE_TO_PRINCIPALS);
        Agent maria = contacts.addAgent(BOOKS, "Maria", id -> new CommissionPlan(id, CommissionPlan.Base.INCOME, BigDecimal.valueOf(30),
                                                                               CommissionPlan.EarnedOn.INVOICE_POSTED,
                                                                               SUB_AGENT_COMMISSIONS, COMMISSIONS_PAYABLE));

        Invoice invoice = invoices.record(juan.id(), maria.id(), "INV-0001", JUNE_1, null, List.of(Sale.onBehalfOf(
                new Sale.Agency(acme.id(), BigDecimal.TEN, DUE_TO_PRINCIPALS), "Refrigerator", COMMISSION_INCOME, new BigDecimal("10000.00"))));
        invoices.receivePayment(invoice.id(), JUNE_1.plusDays(2), new BigDecimal("10000.00"), TRUST);
        settlements.payOut(maria.id(), JUNE_1.plusDays(30), new BigDecimal("300.00"), TRUST);
        settlements.remit(acme.id(), JUNE_1.plusDays(5), new BigDecimal("9000.00"), TRUST);

        assertThat(balance(COMMISSION_INCOME)).as("only the commission is income").isEqualByComparingTo("1000.00");
        assertThat(balance(SUB_AGENT_COMMISSIONS)).isEqualByComparingTo("300.00");
        assertThat(balance(TRUST)).as("10,000 in, 300 to Maria, 9,000 to Acme").isEqualByComparingTo("700.00");
        assertThat(balance(RECEIVABLE)).isZero();
        assertThat(balance(DUE_TO_PRINCIPALS)).isZero();
        assertThat(balance(COMMISSIONS_PAYABLE)).isZero();
        assertThat(contacts.customer(juan.id()).orElseThrow().owes()).isZero();
        assertThat(contacts.agent(maria.id()).orElseThrow().owed()).isZero();
        assertThat(contacts.principal(acme.id()).orElseThrow().owed()).isZero();
    }

    @Test
    void voidingAPostedInvoiceReversesItsBookingTheCommissionAndThePrincipalsShare() {
        Customer juan = contacts.addCustomer(BOOKS, "Juan dela Cruz", 15, RECEIVABLE);
        Principal acme = contacts.addPrincipal(BOOKS, "Acme Appliances", DUE_TO_PRINCIPALS);
        Agent maria = contacts.addAgent(BOOKS, "Maria", id -> new CommissionPlan(id, CommissionPlan.Base.SALE, BigDecimal.valueOf(3),
                                                                               CommissionPlan.EarnedOn.INVOICE_POSTED,
                                                                               SUB_AGENT_COMMISSIONS, COMMISSIONS_PAYABLE));
        Invoice invoice = invoices.record(juan.id(), maria.id(), "INV-0002", JUNE_1, null, List.of(Sale.onBehalfOf(
                new Sale.Agency(acme.id(), BigDecimal.TEN, DUE_TO_PRINCIPALS), "Washer", COMMISSION_INCOME, new BigDecimal("20000.00"))));
        assertThat(balance(SUB_AGENT_COMMISSIONS)).isEqualByComparingTo("600.00");

        invoices.voidInvoice(invoice.id(), JUNE_1.plusDays(1), "the customer cancelled");

        assertThat(balance(RECEIVABLE)).isZero();
        assertThat(balance(COMMISSION_INCOME)).isZero();
        assertThat(balance(DUE_TO_PRINCIPALS)).isZero();
        assertThat(balance(SUB_AGENT_COMMISSIONS)).as("the commission taken back").isZero();
        assertThat(contacts.agent(maria.id()).orElseThrow().owed()).isZero();
        assertThat(contacts.principal(acme.id()).orElseThrow().owed()).isZero();
        assertThat(published).filteredOn(InvoiceEvent.InvoiceVoided.class::isInstance).hasSize(1);
    }

    @Test
    void aRefusedChangeBooksNothingAndPublishesNothing() {
        Vendor ace = contacts.addVendor(BOOKS, "Ace Hardware", 30, PAYABLE, SUPPLIES, true);
        Bill bill = bills.record(ace.id(), "SI-0050", JUNE_1, null, List.of(Expense.of("Tape", SUPPLIES, new BigDecimal("100.00"))));
        published.clear();

        assertThatThrownBy(() -> bills.pay(bill.id(), JUNE_1, new BigDecimal("100.01"), CASH)).isInstanceOf(IllegalArgumentException.class);

        assertThat(balance(PAYABLE)).isEqualByComparingTo("100.00");
        assertThat(bills.paymentsOf(bill.id())).isEmpty();
        assertThat(published).noneMatch(BillEvent.PaymentMade.class::isInstance);
    }
}
