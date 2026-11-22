package io.joshuasalcedo.accounting.domain.income.invoice;

import io.joshuasalcedo.accounting.domain.contact.agent.Agent;
import io.joshuasalcedo.accounting.domain.contact.agent.AgentId;
import io.joshuasalcedo.accounting.domain.contact.customer.Customer;
import io.joshuasalcedo.accounting.domain.contact.principal.Principal;
import io.joshuasalcedo.accounting.domain.core.account.AccountId;
import io.joshuasalcedo.accounting.domain.core.account.ChartOfAccountsId;
import io.joshuasalcedo.accounting.domain.core.journal.Posting;
import io.joshuasalcedo.accounting.domain.income.commission.CommissionEarned;
import io.joshuasalcedo.accounting.domain.income.commission.CommissionPlan;
import io.joshuasalcedo.accounting.domain.income.commission.CommissionPlan.Base;
import io.joshuasalcedo.accounting.domain.income.commission.CommissionPlan.EarnedOn;
import io.joshuasalcedo.accounting.domain.income.payment.Payment;
import io.joshuasalcedo.accounting.domain.liability.tax.VatRate;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Selling, for the business itself and as a principal's agent: what an invoice books, what a principal is owed, and
 * what a sales agent earns, by the agent's plan. The accounts are the commission-agency starter chart's.
 */
class InvoiceTest {

    static final ChartOfAccountsId BOOKS = ChartOfAccountsId.newId();
    static final AccountId TRUST = new AccountId("10500");          // Client trust account
    static final AccountId RECEIVABLE = new AccountId("11000");
    static final AccountId COMMISSION_INCOME = new AccountId("40300");
    static final AccountId SALES = new AccountId("40100");
    static final AccountId DUE_TO_PRINCIPALS = new AccountId("22900");
    static final AccountId OUTPUT_VAT = new AccountId("22100");
    static final AccountId SUB_AGENT_COMMISSIONS = new AccountId("50100");
    static final AccountId COMMISSIONS_PAYABLE = new AccountId("22700");
    static final LocalDate JUNE_1 = LocalDate.of(2026, 6, 1);

    final Customer buyer = Customer.create(BOOKS, "Juan dela Cruz", 15, RECEIVABLE);
    final Principal maker = Principal.create(BOOKS, "Acme Appliances", DUE_TO_PRINCIPALS);
    final Sale.Agency acmeTenPercent = new Sale.Agency(maker.id(), BigDecimal.TEN, DUE_TO_PRINCIPALS);

    Agent agent(Base base, String percent, EarnedOn earnedOn) {
        AgentId id = Agent.newId();
        return Agent.create(id, BOOKS, "Maria", new CommissionPlan(id, base, new BigDecimal(percent), earnedOn,
                                                                    SUB_AGENT_COMMISSIONS, COMMISSIONS_PAYABLE));
    }

    Invoice agencySale(Agent soldBy) {
        return Invoice.enter(buyer, soldBy == null ? null : soldBy.id(), "INV-0001", JUNE_1, JUNE_1.plusDays(15),
                             List.of(Sale.onBehalfOf(acmeTenPercent, "Refrigerator", COMMISSION_INCOME, new BigDecimal("10000.00"))));
    }

    @Test
    void aSaleForAPrincipalIsOnlyTheBusinessesIncomeForItsCommissionTheRestIsOwedToThem() {
        Invoice invoice = agencySale(null);

        Posting posting = invoice.post(OUTPUT_VAT);

        assertThat(posting.lines()).containsExactly(
                Posting.Line.debit(RECEIVABLE, new BigDecimal("10000.00")),
                Posting.Line.credit(COMMISSION_INCOME, new BigDecimal("1000.00")),
                Posting.Line.credit(DUE_TO_PRINCIPALS, new BigDecimal("9000.00")));
        assertThat(invoice.income()).isEqualByComparingTo("1000.00");

        invoice.pullEvents().forEach(maker::on);
        assertThat(maker.owed()).isEqualByComparingTo("9000.00");
        assertThat(maker.remit(JUNE_1.plusDays(5), new BigDecimal("9000.00"), TRUST).posting().lines()).containsExactly(
                Posting.Line.debit(DUE_TO_PRINCIPALS, new BigDecimal("9000.00")), Posting.Line.credit(TRUST, new BigDecimal("9000.00")));
        assertThat(maker.owed()).isZero();
    }

    @Test
    void theBusinessesOwnSaleIsItsIncomeWithOutputVat() {
        Invoice invoice = Invoice.enter(buyer, "INV-0002", JUNE_1,
                                        List.of(Sale.withVat("Installation", SALES, new BigDecimal("2000.00"), VatRate.of("12"))));

        assertThat(invoice.post(OUTPUT_VAT).lines()).containsExactly(
                Posting.Line.debit(RECEIVABLE, new BigDecimal("2240.00")),
                Posting.Line.credit(SALES, new BigDecimal("2000.00")),
                Posting.Line.credit(OUTPUT_VAT, new BigDecimal("240.00")));
        assertThat(invoice.dueDate()).isEqualTo(JUNE_1.plusDays(15));
        assertThatThrownBy(() -> Sale.restore(java.util.UUID.randomUUID(), "Refrigerator", COMMISSION_INCOME,
                                              new BigDecimal("10000.00"), VatRate.of("12"), acmeTenPercent))
                .as("a principal's sale carries no VAT in these books").isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void anAgentOnAShareOfTheBusinessesIncomeEarnsWhenTheSaleIsPosted() {
        Agent maria = agent(Base.INCOME, "30", EarnedOn.INVOICE_POSTED);
        Invoice invoice = agencySale(maria);
        invoice.post(OUTPUT_VAT);

        List<CommissionEarned> earned = invoice.pullEvents().stream().map(maria::on).flatMap(Optional::stream).toList();

        assertThat(earned).singleElement().satisfies(c -> {
            assertThat(c.amount()).isEqualByComparingTo("300.00");
            assertThat(c.posting().lines()).containsExactly(
                    Posting.Line.debit(SUB_AGENT_COMMISSIONS, new BigDecimal("300.00")),
                    Posting.Line.credit(COMMISSIONS_PAYABLE, new BigDecimal("300.00")));
        });
        assertThat(maria.owed()).isEqualByComparingTo("300.00");
        assertThat(maria.pay(JUNE_1.plusDays(30), new BigDecimal("300.00"), TRUST).posting().lines()).containsExactly(
                Posting.Line.debit(COMMISSIONS_PAYABLE, new BigDecimal("300.00")), Posting.Line.credit(TRUST, new BigDecimal("300.00")));
        assertThat(maria.owed()).isZero();
    }

    @Test
    void anAgentOnAPercentOfTheSaleEarnsAsTheCustomerPaysExactlyTheWholeInTheEnd() {
        Agent maria = agent(Base.SALE, "3", EarnedOn.INVOICE_PAID);
        Invoice invoice = agencySale(maria);
        invoice.post(OUTPUT_VAT);
        assertThat(invoice.pullEvents().stream().map(maria::on).flatMap(Optional::stream)).as("nothing until paid").isEmpty();

        invoice.pay(JUNE_1.plusDays(3), new BigDecimal("3333.33"), TRUST);
        invoice.pay(JUNE_1.plusDays(9), new BigDecimal("6666.67"), TRUST);
        List<InvoiceEvent> payments = invoice.pullEvents();
        List<CommissionEarned> earned = payments.stream().map(maria::on).flatMap(Optional::stream).toList();

        assertThat(earned).extracting(CommissionEarned::amount)
                .usingElementComparator(BigDecimal::compareTo).containsExactly(new BigDecimal("100.00"), new BigDecimal("200.00"));
        assertThat(maria.owed()).as("3% of the 10,000 sale").isEqualByComparingTo("300.00");
        assertThat(payments.stream().map(maria::on).flatMap(Optional::stream)).as("the same event earns nothing more").isEmpty();
        Payment first = Payment.of((InvoiceEvent.PaymentReceived) payments.getFirst());
        assertThat(first.posting().lines()).containsExactly(
                Posting.Line.debit(TRUST, new BigDecimal("3333.33")), Posting.Line.credit(RECEIVABLE, new BigDecimal("3333.33")));
        assertThat(invoice.status()).isEqualTo(Invoice.Status.PAID);
    }

    @Test
    void voidingAPostedSaleTakesBackTheCommissionAndWhatThePrincipalWasOwed() {
        Agent maria = agent(Base.INCOME, "30", EarnedOn.INVOICE_POSTED);
        Invoice invoice = agencySale(maria);
        invoice.post(OUTPUT_VAT);
        invoice.pullEvents().forEach(e -> { maria.on(e); maker.on(e); });

        invoice.voidInvoice(JUNE_1.plusDays(2), "the customer cancelled");
        List<InvoiceEvent> voided = invoice.pullEvents();
        List<CommissionEarned> clawbacks = voided.stream().map(maria::on).flatMap(Optional::stream).toList();
        voided.forEach(maker::on);

        assertThat(clawbacks).singleElement().satisfies(c -> {
            assertThat(c.clawback()).isTrue();
            assertThat(c.posting().lines()).containsExactly(
                    Posting.Line.debit(COMMISSIONS_PAYABLE, new BigDecimal("300.00")),
                    Posting.Line.credit(SUB_AGENT_COMMISSIONS, new BigDecimal("300.00")));
        });
        assertThat(maria.owed()).isZero();
        assertThat(maker.owed()).isZero();
    }

    @Test
    void theCustomerKeepsTrackOfTheirInvoicesAndWhatTheyOweFollows() {
        Invoice invoice = agencySale(null);
        invoice.post(OUTPUT_VAT);
        invoice.pay(JUNE_1.plusDays(3), new BigDecimal("4000.00"), TRUST);

        invoice.pullEvents().forEach(buyer::on);

        assertThat(buyer.owes()).isEqualByComparingTo("6000.00");
        assertThat(buyer.overdue(JUNE_1.plusDays(16))).isEqualByComparingTo("6000.00");
        assertThat(Customer.restore(buyer.snapshot()).snapshot()).isEqualTo(buyer.snapshot());
        assertThat(Invoice.restore(invoice.snapshot()).snapshot()).isEqualTo(invoice.snapshot());
    }
}
