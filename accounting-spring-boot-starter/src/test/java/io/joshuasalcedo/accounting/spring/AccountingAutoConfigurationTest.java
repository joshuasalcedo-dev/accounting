package io.joshuasalcedo.accounting.spring;

import io.joshuasalcedo.accounting.application.AccountingService;
import io.joshuasalcedo.accounting.application.ReportingService;
import io.joshuasalcedo.accounting.domain.DomainEvent;
import io.joshuasalcedo.accounting.domain.core.account.Account;
import io.joshuasalcedo.accounting.domain.core.account.ChartOfAccounts;
import io.joshuasalcedo.accounting.domain.core.account.ChartOfAccountsId;
import io.joshuasalcedo.accounting.domain.core.account.DetailType;
import io.joshuasalcedo.accounting.domain.core.money.FiatCurrency;
import org.junit.jupiter.api.Test;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.DefaultApplicationArguments;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.event.EventListener;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The books in a Spring Boot application: on its DataSource, in its transactions, configured by properties. */
class AccountingAutoConfigurationTest {

    static final UUID CHART = UUID.fromString("7c1e8a9e-0000-4000-8000-000000000001");

    final ApplicationContextRunner app = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(
                    org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration.class,
                    org.springframework.boot.jdbc.autoconfigure.DataSourceTransactionManagerAutoConfiguration.class,
                    org.springframework.boot.transaction.autoconfigure.TransactionAutoConfiguration.class,
                    AccountingAutoConfiguration.class))
            .withUserConfiguration(Events.class)
            .withPropertyValues("spring.datasource.url=jdbc:h2:mem:books-" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1",
                                "accounting.schema.name=accounting",
                                "accounting.business.chart-id=" + CHART,
                                "accounting.business.currency=PHP",
                                "accounting.business.industry=commission-agency",
                                "accounting.business.currencies=USD");

    /** Collects the library's events as the application would, with an event listener. */
    @Configuration(proxyBeanMethods = false)
    static class Events {
        final List<DomainEvent> received = new CopyOnWriteArrayList<>();

        @EventListener
        void on(DomainEvent event) {
            received.add(event);
        }

        @Bean
        List<DomainEvent> received() {
            return received;
        }
    }

    static void setUpBooks(org.springframework.context.ApplicationContext context) throws Exception {
        context.getBean(ApplicationRunner.class).run(new DefaultApplicationArguments());
    }

    @Test
    void theBooksAreSetUpFromTheApplicationsProperties() {
        app.run(context -> {
            assertThat(context).hasSingleBean(AccountingService.class).hasSingleBean(ReportingService.class);
            setUpBooks(context);
            setUpBooks(context);

            ChartOfAccounts books = context.getBean(ReportingService.class).chartOfAccounts(new ChartOfAccountsId(CHART));
            assertThat(books.baseCurrency()).isEqualTo(FiatCurrency.PHP);
            assertThat(books.currencies()).contains(FiatCurrency.USD);
            assertThat(books.accounts()).isNotEmpty();
        });
    }

    @Test
    @SuppressWarnings("unchecked")
    void aChangeInsideTheApplicationsTransactionRollsBackWithIt() {
        app.run(context -> {
            setUpBooks(context);
            AccountingService accounting = context.getBean(AccountingService.class);
            TransactionTemplate tx = new TransactionTemplate(context.getBean(PlatformTransactionManager.class));
            List<DomainEvent> events = (List<DomainEvent>) context.getBean("received");
            events.clear();

            ChartOfAccountsId books = new ChartOfAccountsId(CHART);

            assertThatThrownBy(() -> tx.executeWithoutResult(status -> {
                accounting.addAccount(books, "Rolled back", DetailType.CurrentAssets.ALLOWANCE_FOR_BAD_DEBTS);
                accounting.enableCurrency(books, FiatCurrency.EUR);
                throw new IllegalStateException("the sale failed");
            })).hasMessage("the sale failed");

            assertThat(names(context)).doesNotContain("Rolled back");
            assertThat(context.getBean(ReportingService.class).chartOfAccounts(books).currencies()).doesNotContain(FiatCurrency.EUR);
            assertThat(events).as("no event for a change that rolled back").isEmpty();

            tx.executeWithoutResult(status -> {
                accounting.addAccount(books, "Kept", DetailType.CurrentAssets.ALLOWANCE_FOR_BAD_DEBTS);
                accounting.enableCurrency(books, FiatCurrency.EUR);
                assertThat(events).as("nothing announced before the application's commit").isEmpty();
            });

            assertThat(names(context)).contains("Kept");
            assertThat(events).as("the currency enabled, announced once the application's transaction commits")
                    .anyMatch(e -> e instanceof io.joshuasalcedo.accounting.domain.core.account.ChartOfAccountsEvent.CurrencyEnabled c && c.currency() == FiatCurrency.EUR);
        });
    }

    /** An application that makes its own service (acting as a fixed user, say). */
    @Configuration(proxyBeanMethods = false)
    static class OwnService {
        @Bean
        AccountingService accountingService(io.joshuasalcedo.accounting.application.AccountingPorts ports) {
            return new AccountingService(ports).actingAs("billing");
        }
    }

    @Test
    void anApplicationsOwnBeanIsUsedInstead() {
        app.withUserConfiguration(OwnService.class).run(context -> {
            assertThat(context).hasSingleBean(AccountingService.class);
            assertThat(context.getBean(AccountingService.class).actor()).isEqualTo("billing");
        });
    }

    /** Collects tenants' events as the application would. */
    @Configuration(proxyBeanMethods = false)
    static class TenantEvents {
        final List<AccountingTenantEvent> received = new CopyOnWriteArrayList<>();

        @EventListener
        void on(AccountingTenantEvent event) {
            received.add(event);
        }

        @Bean
        List<AccountingTenantEvent> tenantEvents() {
            return received;
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    void manyTenantsBooksEachInASchemaOfItsOwn() {
        app.withUserConfiguration(TenantEvents.class).withPropertyValues("accounting.tenancy=schema").run(context -> {
            assertThat(context).hasSingleBean(io.joshuasalcedo.accounting.infrastructure.AccountingTenants.class)
                    .doesNotHaveBean(AccountingService.class).doesNotHaveBean(ApplicationRunner.class);
            var tenants = context.getBean(io.joshuasalcedo.accounting.infrastructure.AccountingTenants.class);
            var acme = io.joshuasalcedo.accounting.domain.TenantId.of("acme");
            var globex = io.joshuasalcedo.accounting.domain.TenantId.of("globex");
            ChartOfAccountsId books = new ChartOfAccountsId(CHART);
            var setup = new io.joshuasalcedo.accounting.application.dto.BusinessSetup(books, FiatCurrency.PHP, "general", java.util.Set.of());
            tenants.accounting(acme).setUpBooks(setup);
            tenants.accounting(globex).setUpBooks(setup);
            List<AccountingTenantEvent> events = (List<AccountingTenantEvent>) context.getBean("tenantEvents");
            events.clear();

            new TransactionTemplate(context.getBean(PlatformTransactionManager.class)).executeWithoutResult(status ->
                    tenants.accounting(acme).enableCurrency(books, FiatCurrency.EUR));

            assertThat(tenants.reporting(acme).chartOfAccounts(books).currencies()).contains(FiatCurrency.EUR);
            assertThat(tenants.reporting(globex).chartOfAccounts(books).currencies()).doesNotContain(FiatCurrency.EUR);
            assertThat(events).isNotEmpty().allSatisfy(e -> assertThat(e.tenant()).isEqualTo(acme));
        });
    }

    @Test
    void aWrongSettingStopsTheStartWithWhatIsWrong() {
        app.withPropertyValues("accounting.audit=sometimes")
                .run(context -> assertThat(context).hasFailed().getFailure().hasStackTraceContaining("accounting.audit is log or none"));
    }

    static List<String> names(org.springframework.context.ApplicationContext context) {
        return context.getBean(ReportingService.class).chartOfAccounts(new ChartOfAccountsId(CHART))
                .accounts().stream().map(Account::name).toList();
    }
}
