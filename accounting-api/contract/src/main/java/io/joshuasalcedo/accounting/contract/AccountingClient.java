package io.joshuasalcedo.accounting.contract;

import org.springframework.web.client.RestClient;
import org.springframework.web.client.support.RestClientAdapter;
import org.springframework.web.service.invoker.HttpServiceProxyFactory;

import java.util.List;
import java.util.Objects;

/**
 * The accounting API for a caller: each of its interfaces, made by a {@link Transport} from the interface itself, so a
 * client always matches the contract. {@link #http} calls a server over HTTP; {@code accounting-messaging} has one
 * over Kafka.
 *
 * <pre>{@code
 * AccountingClient accounting = AccountingClient.http(RestClient.create("https://books.example.com"));
 * BillView bill = accounting.bills().enterBill(new NewBill(vendorId, "SI-0042", today, null, lines, true));
 * }</pre>
 */
public final class AccountingClient {

    /** Every interface of the API. */
    public static final List<Class<?>> APIS = List.of(VendorApi.class, CustomerApi.class, AgentApi.class, PrincipalApi.class,
                                                      ProductApi.class, BillApi.class, InvoiceApi.class);

    /** Makes an implementation of an API interface that calls the server. */
    @FunctionalInterface
    public interface Transport {
        <T> T create(Class<T> api);
    }

    private final VendorApi vendors;
    private final CustomerApi customers;
    private final AgentApi agents;
    private final PrincipalApi principals;
    private final ProductApi products;
    private final BillApi bills;
    private final InvoiceApi invoices;

    private AccountingClient(Transport transport) {
        Objects.requireNonNull(transport, "transport");
        this.vendors = transport.create(VendorApi.class);
        this.customers = transport.create(CustomerApi.class);
        this.agents = transport.create(AgentApi.class);
        this.principals = transport.create(PrincipalApi.class);
        this.products = transport.create(ProductApi.class);
        this.bills = transport.create(BillApi.class);
        this.invoices = transport.create(InvoiceApi.class);
    }

    /** The API over {@code transport}. */
    public static AccountingClient over(Transport transport) {
        return new AccountingClient(transport);
    }

    /**
     * The API over HTTP, on a {@link RestClient} whose base URL is the server's (its authentication, timeouts and so on
     * set on it). A refused call throws Spring's {@code RestClientResponseException}, its body a {@link Problem}.
     */
    public static AccountingClient http(RestClient restClient) {
        HttpServiceProxyFactory factory = HttpServiceProxyFactory.builderFor(RestClientAdapter.create(restClient)).build();
        return new AccountingClient(factory::createClient);
    }

    public VendorApi vendors() { return vendors; }
    public CustomerApi customers() { return customers; }
    public AgentApi agents() { return agents; }
    public PrincipalApi principals() { return principals; }
    public ProductApi products() { return products; }
    public BillApi bills() { return bills; }
    public InvoiceApi invoices() { return invoices; }
}
