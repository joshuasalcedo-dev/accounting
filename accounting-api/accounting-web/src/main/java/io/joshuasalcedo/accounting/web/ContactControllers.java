package io.joshuasalcedo.accounting.web;

import io.joshuasalcedo.accounting.application.ContactService;
import io.joshuasalcedo.accounting.application.NotFoundException;
import io.joshuasalcedo.accounting.application.SettlementService;
import io.joshuasalcedo.accounting.contract.AgentApi;
import io.joshuasalcedo.accounting.contract.CustomerApi;
import io.joshuasalcedo.accounting.contract.PaymentRequest;
import io.joshuasalcedo.accounting.contract.PrincipalApi;
import io.joshuasalcedo.accounting.contract.VendorApi;
import io.joshuasalcedo.accounting.domain.contact.agent.AgentId;
import io.joshuasalcedo.accounting.domain.contact.customer.CustomerId;
import io.joshuasalcedo.accounting.domain.contact.principal.PrincipalId;
import io.joshuasalcedo.accounting.domain.contact.vendor.Vendor;
import io.joshuasalcedo.accounting.domain.contact.vendor.VendorId;
import io.joshuasalcedo.accounting.domain.core.account.ChartOfAccountsId;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Objects;
import java.util.UUID;

import static io.joshuasalcedo.accounting.web.Views.account;

/** The contacts' interfaces over {@link ContactService} (and {@link SettlementService} for paying agents and principals). */
public final class ContactControllers {

    private ContactControllers() {
    }

    /** {@link VendorApi} over {@link ContactService}. */
    @RestController
    public static class Vendors implements VendorApi {
        private final ContactService contacts;

        public Vendors(ContactService contacts) {
            this.contacts = Objects.requireNonNull(contacts, "contacts");
        }

        @Override
        @ResponseStatus(HttpStatus.CREATED)
        public VendorView addVendor(UUID chartId, NewVendor v) {
            return Views.vendor(contacts.addVendor(new ChartOfAccountsId(chartId), v.name(), v.termsDays(), account(v.payableAccount()),
                                                   account(v.defaultExpenseAccount()), v.vatRegistered()));
        }

        @Override
        public List<VendorView> vendors(UUID chartId) {
            return contacts.vendors(new ChartOfAccountsId(chartId)).stream().map(Views::vendor).toList();
        }

        @Override
        public VendorView vendor(UUID id) {
            return Views.vendor(contacts.vendor(new VendorId(id)).orElseThrow(() -> new NotFoundException("vendor", id)));
        }

        @Override
        public VendorView changeVendor(UUID id, VendorChange c) {
            return Views.vendor(contacts.changeVendor(new VendorId(id), vendor -> {
                Vendor.Snapshot now = vendor.snapshot();
                if (c.name() != null) {
                    vendor.rename(c.name());
                }
                if (c.termsDays() != null) {
                    vendor.changeTerms(c.termsDays());
                }
                if (c.payableAccount() != null || c.defaultExpenseAccount() != null) {
                    vendor.changeAccounts(c.payableAccount() != null ? account(c.payableAccount()) : now.payableAccount(),
                                          c.defaultExpenseAccount() != null ? account(c.defaultExpenseAccount()) : now.defaultExpenseAccount());
                }
                if (c.vatRegistered() != null) {
                    vendor.registerForVat(c.vatRegistered());
                }
            }));
        }
    }

    /** {@link CustomerApi} over {@link ContactService}. */
    @RestController
    public static class Customers implements CustomerApi {
        private final ContactService contacts;

        public Customers(ContactService contacts) {
            this.contacts = Objects.requireNonNull(contacts, "contacts");
        }

        @Override
        @ResponseStatus(HttpStatus.CREATED)
        public CustomerView addCustomer(UUID chartId, NewCustomer c) {
            return Views.customer(contacts.addCustomer(new ChartOfAccountsId(chartId), c.name(), c.termsDays(),
                                                       account(c.receivableAccount())));
        }

        @Override
        public List<CustomerView> customers(UUID chartId) {
            return contacts.customers(new ChartOfAccountsId(chartId)).stream().map(Views::customer).toList();
        }

        @Override
        public CustomerView customer(UUID id) {
            return Views.customer(contacts.customer(new CustomerId(id)).orElseThrow(() -> new NotFoundException("customer", id)));
        }

        @Override
        public CustomerView changeCustomer(UUID id, CustomerChange c) {
            return Views.customer(contacts.changeCustomer(new CustomerId(id), customer -> {
                if (c.name() != null) {
                    customer.rename(c.name());
                }
                if (c.termsDays() != null) {
                    customer.changeTerms(c.termsDays());
                }
                if (c.receivableAccount() != null) {
                    customer.changeReceivableAccount(account(c.receivableAccount()));
                }
            }));
        }
    }

    /** {@link AgentApi} over {@link ContactService} and {@link SettlementService}. */
    @RestController
    public static class Agents implements AgentApi {
        private final ContactService contacts;
        private final SettlementService settlements;

        public Agents(ContactService contacts, SettlementService settlements) {
            this.contacts = Objects.requireNonNull(contacts, "contacts");
            this.settlements = Objects.requireNonNull(settlements, "settlements");
        }

        @Override
        @ResponseStatus(HttpStatus.CREATED)
        public AgentView addAgent(UUID chartId, NewAgent a) {
            return Views.agent(contacts.addAgent(new ChartOfAccountsId(chartId), a.name(), id -> Views.plan(id, a.plan())));
        }

        @Override
        public List<AgentView> agents(UUID chartId) {
            return contacts.agents(new ChartOfAccountsId(chartId)).stream().map(Views::agent).toList();
        }

        @Override
        public AgentView agent(UUID id) {
            return Views.agent(contacts.agent(new AgentId(id)).orElseThrow(() -> new NotFoundException("agent", id)));
        }

        @Override
        public AgentView changeAgent(UUID id, AgentChange c) {
            return Views.agent(contacts.changeAgent(new AgentId(id), agent -> {
                if (c.name() != null) {
                    agent.rename(c.name());
                }
                if (c.plan() != null) {
                    agent.changePlan(Views.plan(agent.id(), c.plan()));
                }
            }));
        }

        @Override
        @ResponseStatus(HttpStatus.CREATED)
        public Payout payOut(UUID id, PaymentRequest p) {
            return Views.payout(settlements.payOut(new AgentId(id), p.date(), p.amount(), account(p.account())));
        }
    }

    /** {@link PrincipalApi} over {@link ContactService} and {@link SettlementService}. */
    @RestController
    public static class Principals implements PrincipalApi {
        private final ContactService contacts;
        private final SettlementService settlements;

        public Principals(ContactService contacts, SettlementService settlements) {
            this.contacts = Objects.requireNonNull(contacts, "contacts");
            this.settlements = Objects.requireNonNull(settlements, "settlements");
        }

        @Override
        @ResponseStatus(HttpStatus.CREATED)
        public PrincipalView addPrincipal(UUID chartId, NewPrincipal p) {
            return Views.principal(contacts.addPrincipal(new ChartOfAccountsId(chartId), p.name(), account(p.dueAccount())));
        }

        @Override
        public List<PrincipalView> principals(UUID chartId) {
            return contacts.principals(new ChartOfAccountsId(chartId)).stream().map(Views::principal).toList();
        }

        @Override
        public PrincipalView principal(UUID id) {
            return Views.principal(contacts.principal(new PrincipalId(id)).orElseThrow(() -> new NotFoundException("principal", id)));
        }

        @Override
        public PrincipalView changePrincipal(UUID id, PrincipalChange c) {
            return Views.principal(contacts.changePrincipal(new PrincipalId(id), principal -> {
                if (c.name() != null) {
                    principal.rename(c.name());
                }
            }));
        }

        @Override
        @ResponseStatus(HttpStatus.CREATED)
        public Remittance remit(UUID id, PaymentRequest p) {
            return Views.remittance(settlements.remit(new PrincipalId(id), p.date(), p.amount(), account(p.account())));
        }
    }
}
