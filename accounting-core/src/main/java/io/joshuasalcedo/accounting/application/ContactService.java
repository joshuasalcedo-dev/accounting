package io.joshuasalcedo.accounting.application;

import io.joshuasalcedo.accounting.domain.contact.agent.Agent;
import io.joshuasalcedo.accounting.domain.contact.agent.AgentId;
import io.joshuasalcedo.accounting.domain.contact.customer.Customer;
import io.joshuasalcedo.accounting.domain.contact.customer.CustomerId;
import io.joshuasalcedo.accounting.domain.contact.principal.Principal;
import io.joshuasalcedo.accounting.domain.contact.principal.PrincipalId;
import io.joshuasalcedo.accounting.domain.contact.vendor.Vendor;
import io.joshuasalcedo.accounting.domain.contact.vendor.VendorId;
import io.joshuasalcedo.accounting.domain.core.account.AccountId;
import io.joshuasalcedo.accounting.domain.core.account.ChartOfAccountsId;
import io.joshuasalcedo.accounting.domain.income.commission.CommissionPlan;

import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;

/**
 * The people the business deals with: vendors, customers, sales agents and principals. Who they are is kept here;
 * what happened with them (their bills, invoices, commissions, shares) is kept by the services of those documents.
 */
public final class ContactService extends BusinessUseCase {

    public ContactService(AccountingPorts ports, BusinessPorts business, AccountingService accounting) {
        super(ports, business, accounting);
    }

    // ---------- vendors ----------

    public Vendor addVendor(ChartOfAccountsId chartId, String name, int termsDays, AccountId payableAccount,
                            AccountId defaultExpenseAccount, boolean vatRegistered) {
        return change(events -> {
            Vendor vendor = Vendor.create(chartId, name, termsDays, payableAccount, defaultExpenseAccount, vatRegistered);
            business.vendors().save(vendor);
            return vendor;
        });
    }

    /** Changes a vendor: {@code change} may rename them, change their terms, accounts or VAT registration. */
    public Vendor changeVendor(VendorId id, Consumer<Vendor> change) {
        return change(events -> {
            Vendor vendor = business.vendors().findById(id).orElseThrow(() -> notFound("vendor", id));
            change.accept(vendor);
            business.vendors().save(vendor);
            return vendor;
        });
    }

    public Optional<Vendor> vendor(VendorId id) {
        return business.vendors().findById(id);
    }

    public List<Vendor> vendors(ChartOfAccountsId chartId) {
        return business.vendors().findByChart(chartId);
    }

    // ---------- customers ----------

    public Customer addCustomer(ChartOfAccountsId chartId, String name, int termsDays, AccountId receivableAccount) {
        return change(events -> {
            Customer customer = Customer.create(chartId, name, termsDays, receivableAccount);
            business.customers().save(customer);
            return customer;
        });
    }

    public Customer changeCustomer(CustomerId id, Consumer<Customer> change) {
        return change(events -> {
            Customer customer = business.customers().findById(id).orElseThrow(() -> notFound("customer", id));
            change.accept(customer);
            business.customers().save(customer);
            return customer;
        });
    }

    public Optional<Customer> customer(CustomerId id) {
        return business.customers().findById(id);
    }

    public List<Customer> customers(ChartOfAccountsId chartId) {
        return business.customers().findByChart(chartId);
    }

    // ---------- sales agents ----------

    /**
     * Adds a sales agent, on the plan {@code plan} makes for their new id (it needs the id, so a plan is the agent's
     * own): {@code id -> new CommissionPlan(id, Base.INCOME, 30, EarnedOn.INVOICE_POSTED, expense, payable)}.
     */
    public Agent addAgent(ChartOfAccountsId chartId, String name, java.util.function.Function<AgentId, CommissionPlan> plan) {
        return change(events -> {
            AgentId id = Agent.newId();
            Agent agent = Agent.create(id, chartId, name, plan.apply(id));
            business.agents().save(agent);
            return agent;
        });
    }

    public Agent changeAgent(AgentId id, Consumer<Agent> change) {
        return change(events -> {
            Agent agent = business.agents().findById(id).orElseThrow(() -> notFound("agent", id));
            change.accept(agent);
            business.agents().save(agent);
            return agent;
        });
    }

    public Optional<Agent> agent(AgentId id) {
        return business.agents().findById(id);
    }

    public List<Agent> agents(ChartOfAccountsId chartId) {
        return business.agents().findByChart(chartId);
    }

    // ---------- principals ----------

    public Principal addPrincipal(ChartOfAccountsId chartId, String name, AccountId dueAccount) {
        return change(events -> {
            Principal principal = Principal.create(chartId, name, dueAccount);
            business.principals().save(principal);
            return principal;
        });
    }

    public Principal changePrincipal(PrincipalId id, Consumer<Principal> change) {
        return change(events -> {
            Principal principal = business.principals().findById(id).orElseThrow(() -> notFound("principal", id));
            change.accept(principal);
            business.principals().save(principal);
            return principal;
        });
    }

    public Optional<Principal> principal(PrincipalId id) {
        return business.principals().findById(id);
    }

    public List<Principal> principals(ChartOfAccountsId chartId) {
        return business.principals().findByChart(chartId);
    }
}
