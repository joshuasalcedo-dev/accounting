package io.joshuasalcedo.accounting.web;

import io.joshuasalcedo.accounting.application.BillService;
import io.joshuasalcedo.accounting.application.CatalogService;
import io.joshuasalcedo.accounting.application.InvoiceService;
import io.joshuasalcedo.accounting.application.NotFoundException;
import io.joshuasalcedo.accounting.contract.BillApi;
import io.joshuasalcedo.accounting.contract.InvoiceApi;
import io.joshuasalcedo.accounting.contract.PaymentRequest;
import io.joshuasalcedo.accounting.contract.ProductApi;
import io.joshuasalcedo.accounting.contract.VoidRequest;
import io.joshuasalcedo.accounting.domain.catalog.Product;
import io.joshuasalcedo.accounting.domain.catalog.ProductId;
import io.joshuasalcedo.accounting.domain.contact.agent.AgentId;
import io.joshuasalcedo.accounting.domain.contact.customer.CustomerId;
import io.joshuasalcedo.accounting.domain.contact.vendor.VendorId;
import io.joshuasalcedo.accounting.domain.core.account.ChartOfAccountsId;
import io.joshuasalcedo.accounting.domain.income.invoice.InvoiceId;
import io.joshuasalcedo.accounting.domain.liability.bill.BillId;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

import static io.joshuasalcedo.accounting.web.Views.account;
import static io.joshuasalcedo.accounting.web.Views.vat;

/** The catalog's, bills' and invoices' interfaces over their services. */
public final class DocumentControllers {

    private DocumentControllers() {
    }

    /** {@link ProductApi} over {@link CatalogService}. */
    @RestController
    public static class Products implements ProductApi {
        private final CatalogService catalog;

        public Products(CatalogService catalog) {
            this.catalog = Objects.requireNonNull(catalog, "catalog");
        }

        @Override
        @ResponseStatus(HttpStatus.CREATED)
        public ProductView addProduct(UUID chartId, NewProduct p) {
            return Views.product(catalog.addProduct(new ChartOfAccountsId(chartId), p.code(), p.name(), Views.form(p.form()),
                                                    account(p.incomeAccount()), account(p.cogsAccount()), p.price(), vat(p.vatPercent())));
        }

        @Override
        public List<ProductView> products(UUID chartId) {
            return catalog.products(new ChartOfAccountsId(chartId)).stream().map(Views::product).toList();
        }

        @Override
        public ProductView productByCode(UUID chartId, String code) {
            return Views.product(catalog.product(new ChartOfAccountsId(chartId), code)
                                         .orElseThrow(() -> new NotFoundException("product with code", code)));
        }

        @Override
        public ProductView product(UUID id) {
            return Views.product(catalog.product(new ProductId(id)).orElseThrow(() -> new NotFoundException("product", id)));
        }

        @Override
        public ProductView changeProduct(UUID id, ProductChange c) {
            return change(id, product -> {
                Product.Snapshot now = product.snapshot();
                if (c.code() != null || c.name() != null) {
                    product.rename(c.code() != null ? c.code() : now.code(), c.name() != null ? c.name() : now.name());
                }
                if (c.price() != null || c.vatPercent() != null) {
                    product.reprice(c.price() != null ? c.price() : now.price(), c.vatPercent() != null ? vat(c.vatPercent()) : now.vat());
                }
                if (c.incomeAccount() != null || c.cogsAccount() != null) {
                    product.changeAccounts(c.incomeAccount() != null ? account(c.incomeAccount()) : now.incomeAccount(),
                                           c.cogsAccount() != null ? account(c.cogsAccount()) : now.cogsAccount());
                }
                if (c.status() == Status.DISCONTINUED && now.status() != Product.Status.DISCONTINUED) {
                    product.discontinue();
                } else if (c.status() == Status.ACTIVE && now.status() != Product.Status.ACTIVE) {
                    product.reactivate();
                }
            });
        }

        @Override
        public ProductView changeAttributes(UUID id, Map<String, String> attributes) {
            return change(id, product -> attributes.forEach((name, value) -> {
                if (value == null) {
                    product.removeAttribute(name);
                } else {
                    product.setAttribute(name, value);
                }
            }));
        }

        @Override
        public ProductView addRecipe(UUID id, Recipe recipe) {
            return change(id, product -> product.addRecipe(Views.recipe(recipe)));
        }

        @Override
        public ProductView linkSupplier(UUID id, UUID vendorId, SupplyTerms t) {
            return change(id, product -> product.linkSupplier(new Product.Supply(new VendorId(vendorId), t.supplierCode(), t.lastCost(),
                                                                                 t.preferred())));
        }

        @Override
        public ProductView unlinkSupplier(UUID id, UUID vendorId) {
            return change(id, product -> product.unlinkSupplier(new VendorId(vendorId)));
        }

        private ProductView change(UUID id, java.util.function.Consumer<Product> change) {
            return Views.product(catalog.changeProduct(new ProductId(id), change));
        }
    }

    /** {@link BillApi} over {@link BillService}. */
    @RestController
    public static class Bills implements BillApi {
        private final BillService bills;

        public Bills(BillService bills) {
            this.bills = Objects.requireNonNull(bills, "bills");
        }

        @Override
        @ResponseStatus(HttpStatus.CREATED)
        public BillView enterBill(NewBill b) {
            var expenses = b.expenses().stream().map(Views::expense).toList();
            VendorId vendor = new VendorId(b.vendorId());
            return Views.bill(b.post() ? bills.record(vendor, b.number(), b.billDate(), b.dueDate(), expenses)
                                       : bills.enter(vendor, b.number(), b.billDate(), b.dueDate(), expenses));
        }

        @Override
        public BillView bill(UUID id) {
            return Views.bill(bills.find(new BillId(id)).orElseThrow(() -> new NotFoundException("bill", id)));
        }

        @Override
        public List<BillView> billsOf(UUID vendorId) {
            return bills.billsOf(new VendorId(vendorId)).stream().map(Views::bill).toList();
        }

        @Override
        public BillView postBill(UUID id) {
            return Views.bill(bills.post(new BillId(id)));
        }

        @Override
        @ResponseStatus(HttpStatus.CREATED)
        public BillPayment payBill(UUID id, PaymentRequest p) {
            return Views.billPayment(bills.pay(new BillId(id), p.date(), p.amount(), account(p.account())));
        }

        @Override
        public List<BillPayment> billPayments(UUID id) {
            return bills.paymentsOf(new BillId(id)).stream().map(Views::billPayment).toList();
        }

        @Override
        public BillView voidBill(UUID id, VoidRequest request) {
            return Views.bill(bills.voidBill(new BillId(id), request.date(), request.reason()));
        }
    }

    /** {@link InvoiceApi} over {@link InvoiceService}. */
    @RestController
    public static class Invoices implements InvoiceApi {
        private final InvoiceService invoices;

        public Invoices(InvoiceService invoices) {
            this.invoices = Objects.requireNonNull(invoices, "invoices");
        }

        @Override
        @ResponseStatus(HttpStatus.CREATED)
        public InvoiceView enterInvoice(NewInvoice i) {
            var sales = i.sales().stream().map(Views::sale).toList();
            CustomerId customer = new CustomerId(i.customerId());
            AgentId agent = i.agentId() == null ? null : new AgentId(i.agentId());
            return Views.invoice(i.post() ? invoices.record(customer, agent, i.number(), i.date(), i.dueDate(), sales)
                                          : invoices.enter(customer, agent, i.number(), i.date(), i.dueDate(), sales));
        }

        @Override
        public InvoiceView invoice(UUID id) {
            return Views.invoice(invoices.find(new InvoiceId(id)).orElseThrow(() -> new NotFoundException("invoice", id)));
        }

        @Override
        public List<InvoiceView> invoicesOf(UUID customerId) {
            return invoices.invoicesOf(new CustomerId(customerId)).stream().map(Views::invoice).toList();
        }

        @Override
        public InvoiceView postInvoice(UUID id) {
            return Views.invoice(invoices.post(new InvoiceId(id)));
        }

        @Override
        @ResponseStatus(HttpStatus.CREATED)
        public InvoicePayment receivePayment(UUID id, PaymentRequest p) {
            return Views.invoicePayment(invoices.receivePayment(new InvoiceId(id), p.date(), p.amount(), account(p.account())));
        }

        @Override
        public List<InvoicePayment> invoicePayments(UUID id) {
            return invoices.paymentsOf(new InvoiceId(id)).stream().map(Views::invoicePayment).toList();
        }

        @Override
        public InvoiceView voidInvoice(UUID id, VoidRequest request) {
            return Views.invoice(invoices.voidInvoice(new InvoiceId(id), request.date(), request.reason()));
        }
    }
}
