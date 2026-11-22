package io.joshuasalcedo.accounting.test;

import io.joshuasalcedo.accounting.application.dto.BusinessSetup;
import io.joshuasalcedo.accounting.domain.DomainEvent;
import io.joshuasalcedo.accounting.domain.TenantId;
import io.joshuasalcedo.accounting.domain.core.account.Account;
import io.joshuasalcedo.accounting.domain.core.account.ChartOfAccountsId;
import io.joshuasalcedo.accounting.domain.core.account.DetailType;
import io.joshuasalcedo.accounting.domain.core.money.FiatCurrency;
import io.joshuasalcedo.accounting.infrastructure.AccountingStorage;
import io.joshuasalcedo.accounting.infrastructure.AccountingTenants;
import org.junit.jupiter.api.Test;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Many tenants' books in one database, each in a schema of its own, none seeing another's. */
class TenantsTest {

    static final ChartOfAccountsId BOOKS = new ChartOfAccountsId(UUID.fromString("0f0f0f0f-0000-4000-8000-000000000001"));

    final Properties database = Databases.h2();
    final List<Map.Entry<TenantId, DomainEvent>> events = new CopyOnWriteArrayList<>();
    final AccountingTenants tenants = AccountingTenants.builder()
            .storage(() -> AccountingStorage.builder().properties(database))
            .publisher(tenant -> event -> events.add(Map.entry(tenant, event)))
            .build();
    final TenantId acme = TenantId.of("acme");
    final TenantId globex = TenantId.of("Globex");

    @Test
    void eachTenantsBooksAreKeptInASchemaOfTheirOwn() throws Exception {
        tenants.accounting(acme).setUpBooks(new BusinessSetup(BOOKS, FiatCurrency.PHP, "general", Set.of()));
        tenants.accounting(globex).setUpBooks(new BusinessSetup(BOOKS, FiatCurrency.USD, "general", Set.of()));

        tenants.accounting(acme).addAccount(BOOKS, "Acme's own petty cash", DetailType.CurrentAssets.ALLOWANCE_FOR_BAD_DEBTS);

        assertThat(tenants.reporting(acme).chartOfAccounts(BOOKS).baseCurrency()).isEqualTo(FiatCurrency.PHP);
        assertThat(tenants.reporting(globex).chartOfAccounts(BOOKS).baseCurrency())
                .as("the same chart id, another tenant's books").isEqualTo(FiatCurrency.USD);
        assertThat(names(acme)).contains("Acme's own petty cash");
        assertThat(names(globex)).doesNotContain("Acme's own petty cash");
        assertThat(schemas()).contains("TENANT_ACME", "TENANT_GLOBEX");
        assertThat(tenants.schemaOf(globex)).isEqualTo("tenant_globex");
    }

    @Test
    void anEventSaysWhoseBooksChanged() {
        tenants.accounting(acme).setUpBooks(new BusinessSetup(BOOKS, FiatCurrency.PHP, "general", Set.of()));
        events.clear();

        tenants.accounting(acme).enableCurrency(BOOKS, FiatCurrency.EUR);

        assertThat(events).isNotEmpty().allSatisfy(e -> assertThat(e.getKey()).isEqualTo(acme));
    }

    @Test
    void aTenantIdCanOnlyBeAPlainName() {
        assertThatThrownBy(() -> TenantId.of("acme; drop table account")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> TenantId.of("1acme")).isInstanceOf(IllegalArgumentException.class);
        assertThat(TenantId.of(" North_Branch ").value()).isEqualTo("north_branch");
    }

    List<String> names(TenantId tenant) {
        return tenants.reporting(tenant).chartOfAccounts(BOOKS).accounts().stream().map(Account::name).toList();
    }

    List<String> schemas() throws Exception {
        List<String> out = new ArrayList<>();
        try (Connection c = DriverManager.getConnection(database.getProperty(AccountingStorage.URL),
                                                        database.getProperty(AccountingStorage.USERNAME),
                                                        database.getProperty(AccountingStorage.PASSWORD));
             ResultSet rs = c.getMetaData().getSchemas()) {
            while (rs.next()) {
                out.add(rs.getString(1));
            }
        }
        return out;
    }
}
