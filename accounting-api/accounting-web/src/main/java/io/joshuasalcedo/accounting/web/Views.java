package io.joshuasalcedo.accounting.web;

import io.joshuasalcedo.accounting.contract.AgentApi;
import io.joshuasalcedo.accounting.contract.BillApi;
import io.joshuasalcedo.accounting.contract.CustomerApi;
import io.joshuasalcedo.accounting.contract.DocumentRef;
import io.joshuasalcedo.accounting.contract.DocumentStatus;
import io.joshuasalcedo.accounting.contract.InvoiceApi;
import io.joshuasalcedo.accounting.contract.PrincipalApi;
import io.joshuasalcedo.accounting.contract.ProductApi;
import io.joshuasalcedo.accounting.contract.VendorApi;
import io.joshuasalcedo.accounting.domain.DomainClock;
import io.joshuasalcedo.accounting.domain.catalog.Product;
import io.joshuasalcedo.accounting.domain.catalog.ProductForm;
import io.joshuasalcedo.accounting.domain.catalog.ProductId;
import io.joshuasalcedo.accounting.domain.contact.agent.Agent;
import io.joshuasalcedo.accounting.domain.contact.customer.Customer;
import io.joshuasalcedo.accounting.domain.contact.principal.Principal;
import io.joshuasalcedo.accounting.domain.contact.principal.PrincipalId;
import io.joshuasalcedo.accounting.domain.contact.vendor.Vendor;
import io.joshuasalcedo.accounting.domain.core.account.AccountId;
import io.joshuasalcedo.accounting.domain.income.commission.CommissionPayout;
import io.joshuasalcedo.accounting.domain.income.commission.CommissionPlan;
import io.joshuasalcedo.accounting.domain.income.invoice.Invoice;
import io.joshuasalcedo.accounting.domain.income.invoice.Sale;
import io.joshuasalcedo.accounting.domain.liability.bill.Bill;
import io.joshuasalcedo.accounting.domain.liability.bill.Expense;
import io.joshuasalcedo.accounting.domain.liability.payment.Remittance;
import io.joshuasalcedo.accounting.domain.liability.tax.VatRate;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

/** The contract's records from the domain's things, and the domain's values from the contract's. */
final class Views {

    private Views() {
    }

    /** Today, for what is overdue. */
    static LocalDate today() {
        return LocalDate.ofInstant(DomainClock.now(), ZoneOffset.UTC);
    }

    // ---------------------------------------------------------------------------------------------- values in

    static AccountId account(String code) {
        return code == null || code.isBlank() ? null : new AccountId(code.strip());
    }

    static VatRate vat(BigDecimal percent) {
        return percent == null ? null : new VatRate(percent);
    }

    static CommissionPlan plan(io.joshuasalcedo.accounting.domain.contact.agent.AgentId agent, AgentApi.CommissionPlan p) {
        return new CommissionPlan(agent, CommissionPlan.Base.valueOf(p.base().name()), p.percent(),
                                  CommissionPlan.EarnedOn.valueOf(p.earnedOn().name()), account(p.expenseAccount()),
                                  account(p.payableAccount()));
    }

    static ProductForm form(ProductApi.Form f) {
        return switch (f.kind()) {
            case STOCKED -> new ProductForm.Stocked(account(f.inventoryAccount()));
            case SERVICE -> new ProductForm.Service();
            case DIGITAL -> new ProductForm.Digital(f.licences());
            case MANUFACTURED -> new ProductForm.Manufactured(
                    f.assembly() == null ? null : ProductForm.Manufactured.Assembly.valueOf(f.assembly().name()),
                    account(f.inventoryAccount()), f.recipes() == null ? List.of() : f.recipes().stream().map(Views::recipe).toList());
        };
    }

    static ProductForm.Recipe recipe(ProductApi.Recipe r) {
        return new ProductForm.Recipe(r.from(), r.components().stream()
                .map(c -> new ProductForm.Recipe.Component(new ProductId(c.product()), c.quantity())).toList(), r.yield());
    }

    static Expense expense(BillApi.ExpenseLine line) {
        return line.vatPercent() == null ? Expense.of(line.description(), account(line.account()), line.net())
                : Expense.withVat(line.description(), account(line.account()), line.net(), vat(line.vatPercent()));
    }

    static Sale sale(InvoiceApi.SaleLine line) {
        if (line.agency() != null) {
            InvoiceApi.Agency a = line.agency();
            return Sale.onBehalfOf(new Sale.Agency(new PrincipalId(a.principalId()), a.commissionPercent(), account(a.dueToPrincipal())),
                                   line.description(), account(line.account()), line.price());
        }
        return line.vatPercent() == null ? Sale.of(line.description(), account(line.account()), line.price())
                : Sale.withVat(line.description(), account(line.account()), line.price(), vat(line.vatPercent()));
    }

    // ---------------------------------------------------------------------------------------------- views out

    private static String code(AccountId account) {
        return account == null ? null : account.value();
    }

    private static BigDecimal percent(VatRate rate) {
        return rate == null ? null : rate.percent();
    }

    private static DocumentStatus status(Enum<?> status) {
        return DocumentStatus.valueOf(status.name());
    }

    static VendorApi.VendorView vendor(Vendor vendor) {
        Vendor.Snapshot s = vendor.snapshot();
        return new VendorApi.VendorView(s.id().value(), s.chartId().value(), s.name(), s.termsDays(), code(s.payableAccount()),
                code(s.defaultExpenseAccount()), s.vatRegistered(), vendor.owed(), vendor.overdue(today()),
                s.bills().stream().map(b -> new DocumentRef(b.bill().value(), b.number(), b.date(), b.dueDate(), b.total(),
                                                            b.balance(), status(b.status()))).toList(), s.version());
    }

    static CustomerApi.CustomerView customer(Customer customer) {
        Customer.Snapshot s = customer.snapshot();
        return new CustomerApi.CustomerView(s.id().value(), s.chartId().value(), s.name(), s.termsDays(), code(s.receivableAccount()),
                customer.owes(), customer.overdue(today()),
                s.invoices().stream().map(i -> new DocumentRef(i.invoice().value(), i.number(), i.date(), i.dueDate(), i.total(),
                                                               i.balance(), status(i.status()))).toList(), s.version());
    }

    static AgentApi.CommissionPlan plan(CommissionPlan p) {
        return new AgentApi.CommissionPlan(AgentApi.Base.valueOf(p.base().name()), p.percent(),
                                           AgentApi.EarnedOn.valueOf(p.earnedOn().name()), code(p.expenseAccount()),
                                           code(p.payableAccount()));
    }

    static AgentApi.Payout payout(CommissionPayout p) {
        return new AgentApi.Payout(p.agent().value(), p.number(), p.date(), p.amount(), code(p.paidFrom()));
    }

    static AgentApi.AgentView agent(Agent agent) {
        Agent.Snapshot s = agent.snapshot();
        return new AgentApi.AgentView(s.id().value(), s.chartId().value(), s.name(), plan(s.plan()), agent.earned(), agent.paid(),
                agent.owed(),
                s.commissions().stream().map(c -> new AgentApi.Commission(c.invoice().value(), c.invoiceNumber(), c.date(),
                                                                          c.amount(), c.clawback())).toList(),
                s.payouts().stream().map(Views::payout).toList(), s.version());
    }

    static PrincipalApi.Remittance remittance(Remittance r) {
        return new PrincipalApi.Remittance(r.principal().value(), r.number(), r.date(), r.amount(), code(r.paidFrom()));
    }

    static PrincipalApi.PrincipalView principal(Principal principal) {
        Principal.Snapshot s = principal.snapshot();
        return new PrincipalApi.PrincipalView(s.id().value(), s.chartId().value(), s.name(), code(s.dueAccount()),
                principal.collected(), principal.remitted(), principal.owed(),
                s.shares().stream().map(x -> new PrincipalApi.Share(x.invoice().value(), x.number(), x.date(), x.amount())).toList(),
                s.remittances().stream().map(Views::remittance).toList(), s.version());
    }

    static ProductApi.Form form(ProductForm form) {
        return switch (form) {
            case ProductForm.Stocked st -> new ProductApi.Form(ProductApi.Kind.STOCKED, code(st.inventoryAccount()), null, null, null);
            case ProductForm.Service ignored -> new ProductApi.Form(ProductApi.Kind.SERVICE, null, null, null, null);
            case ProductForm.Digital d -> new ProductApi.Form(ProductApi.Kind.DIGITAL, null, d.licences(), null, null);
            case ProductForm.Manufactured m -> new ProductApi.Form(ProductApi.Kind.MANUFACTURED, code(m.inventoryAccount()), null,
                    ProductApi.Assembly.valueOf(m.assembly().name()),
                    m.recipes().stream().map(r -> new ProductApi.Recipe(r.from(), r.components().stream()
                            .map(c -> new ProductApi.Component(c.product().value(), c.quantity())).toList(), r.yield())).toList());
        };
    }

    static ProductApi.ProductView product(Product product) {
        Product.Snapshot s = product.snapshot();
        return new ProductApi.ProductView(s.id().value(), s.chartId().value(), s.code(), s.name(), form(s.form()),
                code(s.incomeAccount()), code(s.cogsAccount()), s.price(), percent(s.vat()),
                s.suppliers().stream().map(x -> new ProductApi.Supplier(x.vendor().value(), x.supplierCode(), x.lastCost(),
                                                                        x.preferred())).toList(),
                s.attributes(), ProductApi.Status.valueOf(s.status().name()), s.version());
    }

    static BillApi.BillView bill(Bill bill) {
        Bill.Snapshot s = bill.snapshot();
        return new BillApi.BillView(s.id().value(), s.chartId().value(), s.vendorId().value(), s.number(), s.billDate(), s.dueDate(),
                code(s.payableAccount()),
                s.expenses().stream().map(x -> {
                    Expense e = Expense.restore(x);
                    return new BillApi.Expense(x.id(), x.description(), code(x.account()), x.net(), percent(x.vat()), e.vat(), e.gross());
                }).toList(),
                bill.net(), bill.vat(), bill.total(), bill.paid(), bill.balance(), status(s.status()), s.voidReason(),
                s.payments().stream().map(p -> new BillApi.Paid(p.number(), p.date(), p.amount(), code(p.paidFrom()))).toList(),
                s.version());
    }

    static BillApi.BillPayment billPayment(io.joshuasalcedo.accounting.domain.liability.payment.Payment payment) {
        var s = payment.snapshot();
        return new BillApi.BillPayment(s.id().value(), s.bill().value(), s.vendor().value(), s.billNumber(), s.number(), s.date(),
                                       s.amount(), code(s.paidFrom()), code(s.payableAccount()));
    }

    static InvoiceApi.InvoiceView invoice(Invoice invoice) {
        Invoice.Snapshot s = invoice.snapshot();
        return new InvoiceApi.InvoiceView(s.id().value(), s.chartId().value(), s.customerId().value(),
                s.agent() == null ? null : s.agent().value(), s.number(), s.date(), s.dueDate(), code(s.receivableAccount()),
                s.sales().stream().map(x -> {
                    Sale sale = Sale.restore(x);
                    InvoiceApi.Agency agency = x.agency() == null ? null
                            : new InvoiceApi.Agency(x.agency().principal().value(), x.agency().commissionPercent(),
                                                    code(x.agency().dueToPrincipal()));
                    return new InvoiceApi.Sale(x.id(), x.description(), code(x.account()), x.price(), percent(x.vat()), agency,
                                               sale.income(), sale.dueToPrincipal(), sale.vat(), sale.gross());
                }).toList(),
                invoice.sales(), invoice.income(), invoice.vat(), invoice.total(), invoice.paid(), invoice.balance(),
                status(s.status()), s.voidReason(),
                s.payments().stream().map(p -> new InvoiceApi.Received(p.number(), p.date(), p.amount(), code(p.paidInto()))).toList(),
                s.version());
    }

    static InvoiceApi.InvoicePayment invoicePayment(io.joshuasalcedo.accounting.domain.income.payment.Payment payment) {
        var s = payment.snapshot();
        return new InvoiceApi.InvoicePayment(s.id().value(), s.invoice().value(), s.customer().value(), s.invoiceNumber(),
                                             s.number(), s.date(), s.amount(), code(s.paidInto()), code(s.receivableAccount()));
    }
}
