package io.joshuasalcedo.accounting.application;

import io.joshuasalcedo.accounting.application.dto.TaxAccounts;
import io.joshuasalcedo.accounting.application.repository.AgentRepository;
import io.joshuasalcedo.accounting.application.repository.BillPaymentRepository;
import io.joshuasalcedo.accounting.application.repository.BillRepository;
import io.joshuasalcedo.accounting.application.repository.CustomerRepository;
import io.joshuasalcedo.accounting.application.repository.InvoicePaymentRepository;
import io.joshuasalcedo.accounting.application.repository.InvoiceRepository;
import io.joshuasalcedo.accounting.application.repository.PrincipalRepository;
import io.joshuasalcedo.accounting.application.repository.ProductRepository;
import io.joshuasalcedo.accounting.application.repository.VendorRepository;
import io.joshuasalcedo.accounting.domain.catalog.Product;
import io.joshuasalcedo.accounting.domain.contact.agent.Agent;
import io.joshuasalcedo.accounting.domain.contact.customer.Customer;
import io.joshuasalcedo.accounting.domain.contact.principal.Principal;
import io.joshuasalcedo.accounting.domain.contact.vendor.Vendor;
import io.joshuasalcedo.accounting.domain.core.account.ChartOfAccountsId;
import io.joshuasalcedo.accounting.domain.income.invoice.Invoice;
import io.joshuasalcedo.accounting.domain.liability.bill.Bill;

import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;

/**
 * What the business side of the books needs from outside, next to {@link AccountingPorts}: where contacts, the
 * catalog, bills, invoices and their payments are kept, and where VAT goes. The application builds it once with its
 * own implementations ({@code accounting-persistence} has them for a database), or uses {@link #inMemory} for tests and
 * prototypes.
 */
public record BusinessPorts(VendorRepository vendors, CustomerRepository customers, AgentRepository agents,
                            PrincipalRepository principals, ProductRepository products, BillRepository bills,
                            InvoiceRepository invoices, BillPaymentRepository billPayments,
                            InvoicePaymentRepository invoicePayments, TaxAccounts taxes) {

    public BusinessPorts {
        Objects.requireNonNull(vendors, "vendors");
        Objects.requireNonNull(customers, "customers");
        Objects.requireNonNull(agents, "agents");
        Objects.requireNonNull(principals, "principals");
        Objects.requireNonNull(products, "products");
        Objects.requireNonNull(bills, "bills");
        Objects.requireNonNull(invoices, "invoices");
        Objects.requireNonNull(billPayments, "billPayments");
        Objects.requireNonNull(invoicePayments, "invoicePayments");
        taxes = taxes == null ? TaxAccounts.none() : taxes;
    }

    /** The same ports, with VAT kept on these accounts. */
    public BusinessPorts withTaxes(TaxAccounts taxes) {
        return new BusinessPorts(vendors, customers, agents, principals, products, bills, invoices, billPayments, invoicePayments, taxes);
    }

    /**
     * Everything kept in memory, as snapshots (what is loaded is a copy, as from a database), for tests and
     * prototypes. Nothing is rolled back with a failed transaction.
     */
    public static BusinessPorts inMemory() {
        Store<Vendor, Vendor.Snapshot> vendors = new Store<>(Vendor::snapshot, Vendor::restore);
        Store<Customer, Customer.Snapshot> customers = new Store<>(Customer::snapshot, Customer::restore);
        Store<Agent, Agent.Snapshot> agents = new Store<>(Agent::snapshot, Agent::restore);
        Store<Principal, Principal.Snapshot> principals = new Store<>(Principal::snapshot, Principal::restore);
        Store<Product, Product.Snapshot> products = new Store<>(Product::snapshot, Product::restore);
        Store<Bill, Bill.Snapshot> bills = new Store<>(Bill::snapshot, Bill::restore);
        Store<Invoice, Invoice.Snapshot> invoices = new Store<>(Invoice::snapshot, Invoice::restore);
        Store<io.joshuasalcedo.accounting.domain.liability.payment.Payment, io.joshuasalcedo.accounting.domain.liability.payment.Payment.Snapshot>
                billPayments = new Store<>(io.joshuasalcedo.accounting.domain.liability.payment.Payment::snapshot,
                                           io.joshuasalcedo.accounting.domain.liability.payment.Payment::restore);
        Store<io.joshuasalcedo.accounting.domain.income.payment.Payment, io.joshuasalcedo.accounting.domain.income.payment.Payment.Snapshot>
                invoicePayments = new Store<>(io.joshuasalcedo.accounting.domain.income.payment.Payment::snapshot,
                                              io.joshuasalcedo.accounting.domain.income.payment.Payment::restore);
        return new BusinessPorts(
                new VendorRepository() {
                    public void save(Vendor v) { vendors.put(v.id(), v); }
                    public Optional<Vendor> findById(io.joshuasalcedo.accounting.domain.contact.vendor.VendorId id) { return vendors.get(id); }
                    public List<Vendor> findByChart(ChartOfAccountsId c) {
                        return vendors.all(v -> v.chartId().equals(c), Comparator.comparing(Vendor::name, String.CASE_INSENSITIVE_ORDER));
                    }
                },
                new CustomerRepository() {
                    public void save(Customer v) { customers.put(v.id(), v); }
                    public Optional<Customer> findById(io.joshuasalcedo.accounting.domain.contact.customer.CustomerId id) { return customers.get(id); }
                    public List<Customer> findByChart(ChartOfAccountsId c) {
                        return customers.all(v -> v.chartId().equals(c), Comparator.comparing(Customer::name, String.CASE_INSENSITIVE_ORDER));
                    }
                },
                new AgentRepository() {
                    public void save(Agent v) { agents.put(v.id(), v); }
                    public Optional<Agent> findById(io.joshuasalcedo.accounting.domain.contact.agent.AgentId id) { return agents.get(id); }
                    public List<Agent> findByChart(ChartOfAccountsId c) {
                        return agents.all(v -> v.chartId().equals(c), Comparator.comparing(Agent::name, String.CASE_INSENSITIVE_ORDER));
                    }
                },
                new PrincipalRepository() {
                    public void save(Principal v) { principals.put(v.id(), v); }
                    public Optional<Principal> findById(io.joshuasalcedo.accounting.domain.contact.principal.PrincipalId id) { return principals.get(id); }
                    public List<Principal> findByChart(ChartOfAccountsId c) {
                        return principals.all(v -> v.chartId().equals(c), Comparator.comparing(Principal::name, String.CASE_INSENSITIVE_ORDER));
                    }
                },
                new ProductRepository() {
                    public void save(Product v) { products.put(v.id(), v); }
                    public Optional<Product> findById(io.joshuasalcedo.accounting.domain.catalog.ProductId id) { return products.get(id); }
                    public List<Product> findByChart(ChartOfAccountsId c) {
                        return products.all(v -> v.chartId().equals(c), Comparator.comparing(Product::code));
                    }
                    public Optional<Product> findByCode(ChartOfAccountsId c, String code) {
                        return findByChart(c).stream().filter(p -> p.code().equalsIgnoreCase(code.strip())).findFirst();
                    }
                },
                new BillRepository() {
                    public void save(Bill v) { bills.put(v.id(), v); }
                    public Optional<Bill> findById(io.joshuasalcedo.accounting.domain.liability.bill.BillId id) { return bills.get(id); }
                    public List<Bill> findByVendor(io.joshuasalcedo.accounting.domain.contact.vendor.VendorId vendor) {
                        return bills.all(b -> b.vendorId().equals(vendor), Comparator.comparing(Bill::billDate));
                    }
                },
                new InvoiceRepository() {
                    public void save(Invoice v) { invoices.put(v.id(), v); }
                    public Optional<Invoice> findById(io.joshuasalcedo.accounting.domain.income.invoice.InvoiceId id) { return invoices.get(id); }
                    public List<Invoice> findByCustomer(io.joshuasalcedo.accounting.domain.contact.customer.CustomerId customer) {
                        return invoices.all(i -> i.customerId().equals(customer), Comparator.comparing(Invoice::date));
                    }
                },
                new BillPaymentRepository() {
                    public void save(io.joshuasalcedo.accounting.domain.liability.payment.Payment v) { billPayments.put(v.id(), v); }
                    public Optional<io.joshuasalcedo.accounting.domain.liability.payment.Payment> findById(
                            io.joshuasalcedo.accounting.domain.liability.payment.PaymentId id) { return billPayments.get(id); }
                    public List<io.joshuasalcedo.accounting.domain.liability.payment.Payment> findByBill(
                            io.joshuasalcedo.accounting.domain.liability.bill.BillId bill) {
                        return billPayments.all(p -> p.bill().equals(bill),
                                                Comparator.comparingInt(io.joshuasalcedo.accounting.domain.liability.payment.Payment::number));
                    }
                },
                new InvoicePaymentRepository() {
                    public void save(io.joshuasalcedo.accounting.domain.income.payment.Payment v) { invoicePayments.put(v.id(), v); }
                    public Optional<io.joshuasalcedo.accounting.domain.income.payment.Payment> findById(
                            io.joshuasalcedo.accounting.domain.income.payment.PaymentId id) { return invoicePayments.get(id); }
                    public List<io.joshuasalcedo.accounting.domain.income.payment.Payment> findByInvoice(
                            io.joshuasalcedo.accounting.domain.income.invoice.InvoiceId invoice) {
                        return invoicePayments.all(p -> p.invoice().equals(invoice),
                                                   Comparator.comparingInt(io.joshuasalcedo.accounting.domain.income.payment.Payment::number));
                    }
                },
                TaxAccounts.none());
    }

    /** Things kept as snapshots, by id. */
    private static final class Store<A, S> {
        private final ConcurrentHashMap<Object, S> byId = new ConcurrentHashMap<>();
        private final Function<A, S> snapshot;
        private final Function<S, A> restore;

        Store(Function<A, S> snapshot, Function<S, A> restore) {
            this.snapshot = snapshot;
            this.restore = restore;
        }

        void put(Object id, A thing) {
            byId.put(Objects.requireNonNull(id, "id"), snapshot.apply(Objects.requireNonNull(thing, "thing")));
        }

        Optional<A> get(Object id) {
            return Optional.ofNullable(byId.get(id)).map(restore);
        }

        List<A> all(java.util.function.Predicate<A> which, Comparator<A> order) {
            return byId.values().stream().map(restore).filter(which).sorted(order).toList();
        }
    }
}
