package io.joshuasalcedo.accounting.application.template;

import io.joshuasalcedo.accounting.application.dto.Industry;
import io.joshuasalcedo.accounting.domain.core.account.Account;
import io.joshuasalcedo.accounting.domain.core.account.AccountCategory;
import io.joshuasalcedo.accounting.domain.core.account.AccountId;
import io.joshuasalcedo.accounting.domain.core.account.ChartOfAccounts;
import io.joshuasalcedo.accounting.domain.core.account.DetailType;
import io.joshuasalcedo.accounting.domain.core.service.ChartOfAccountsService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static io.joshuasalcedo.accounting.domain.core.money.FiatCurrency.PHP;
import static io.joshuasalcedo.accounting.domain.core.money.FiatCurrency.USD;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ResourceChartTemplatesTest {

    private static final String HEADER = "Code,Name,Account type,Detail type\n";

    private final ResourceChartTemplates templates = new ResourceChartTemplates();
    private final ChartOfAccountsService charts = new ChartOfAccountsService();

    @Test
    void theIndexNamesEveryIndustryFolderAndReadsTheSameAsTheFolders() {
        Path folder = Path.of("src/main/resources/templates/accounts");
        ResourceChartTemplates fromFolders = new ResourceChartTemplates(folder);

        assertThat(templates.industries()).as("index.txt must list every industry folder; add the missing names")
                .extracting(Industry::code)
                .containsExactlyInAnyOrderElementsOf(fromFolders.industries().stream().map(Industry::code).toList());
        for (ChartTemplate template : templates.findAll()) {
            assertThat(template.accounts()).isEqualTo(
                    fromFolders.findByIndustry(template.industry().code()).orElseThrow().accounts());
        }
    }

    @Test
    void theIndustriesAreTheFolders() {
        assertThat(templates.industries()).extracting(Industry::code).contains(
                "general", "freelancer", "retail", "short-term-rental", "personal").hasSize(17);
        assertThat(templates.findByIndustry("retail").orElseThrow().industry().name()).isEqualTo("Retail / e-commerce");
        assertThat(templates.findByIndustry("no-such-industry")).isEmpty();
    }

    @Test
    void everyIndustryCreatesAWorkingChart() {
        for (ChartTemplate template : templates.findAll()) {
            ChartOfAccounts chart = charts.create(PHP, template.toAccounts(PHP));

            assertThat(chart.accounts()).as(template.industry().code()).hasSize(template.accounts().size());
            for (AccountCategory category : AccountCategory.values()) {
                assertThat(chart.accounts(category)).as(template.industry().code() + " " + category).isNotEmpty();
            }
            assertThat(chart.accounts()).as(template.industry().code() + " can close its year")
                    .anyMatch(a -> a.detailType() == DetailType.OwnersEquity.RETAINED_EARNINGS);
            assertThat(chart.accounts()).allMatch(a -> a.currency().equals(PHP));
        }
    }

    @Test
    void anIndustryAddsItsOwnAccountsToTheCommonOnes() {
        ChartTemplate general = templates.findByIndustry(Industry.GENERAL).orElseThrow();
        ChartTemplate retail = templates.findByIndustry("retail").orElseThrow();
        ChartTemplate personal = templates.findByIndustry("personal").orElseThrow();

        assertThat(retail.accounts()).containsAll(general.accounts());
        assertThat(retail.accounts()).anyMatch(a -> a.name().equals("Retail sales"));
        assertThat(personal.accounts()).noneMatch(a -> a.name().equals("Payroll expenses"));
        assertThat(personal.accounts()).anyMatch(a -> a.detail() == DetailType.Expenses.GROCERIES);
    }

    @Test
    void aNewFolderIsANewIndustry(@TempDir Path folder) throws IOException {
        Files.writeString(folder.resolve("common.csv"), HEADER
                + "10200,Cash in bank,Cash and cash equivalents,Cash and cash equivalents\n"
                + "30300,Retained earnings,Owner's equity,Retained earnings\n");
        Path bakery = Files.createDirectory(folder.resolve("bakery"));
        Files.writeString(bakery.resolve("industry.properties"), "name=Bakery\ndescription=Bread and pastries\n");
        Files.writeString(bakery.resolve("accounts.csv"), HEADER
                + "40300,\"Bread, cakes and pastries\",Income,Sales - retail\n");
        Files.createDirectory(folder.resolve("not-an-industry")); // no industry.properties

        ResourceChartTemplates own = new ResourceChartTemplates(folder);

        assertThat(own.industries()).extracting(Industry::code).containsExactly("bakery");
        assertThat(own.findByIndustry("bakery").orElseThrow().accounts())
                .extracting(AccountTemplate::name)
                .containsExactly("Cash in bank", "Retained earnings", "Bread, cakes and pastries");
    }

    @Test
    void anAccountCanBeKeptInItsOwnCurrency(@TempDir Path folder) throws IOException {
        Files.writeString(folder.resolve("common.csv"), HEADER);
        Path agency = Files.createDirectory(folder.resolve("agency"));
        Files.writeString(agency.resolve("industry.properties"), "name=Agency\n");
        Files.writeString(agency.resolve("accounts.csv"), "Code,Name,Account type,Detail type,Currency\n"
                + "10200,Cash in bank,Cash and cash equivalents,Cash and cash equivalents,\n"
                + "40100,Commissions,Income,Service/Fee income,USD\n");

        List<Account> accounts = new ResourceChartTemplates(folder).findByIndustry("agency").orElseThrow()
                .toAccounts(PHP);
        ChartOfAccounts chart = charts.create(PHP, accounts);

        assertThat(accounts).extracting(a -> a.id().value() + " " + a.currency().code())
                .containsExactly("10200 PHP", "40100 USD");
        assertThat(chart.isEnabled(USD)).isTrue();
    }

    @Test
    void anUnknownCurrencyNamesTheFileAndLine(@TempDir Path folder) throws IOException {
        Files.writeString(folder.resolve("common.csv"), HEADER);
        Path shop = Files.createDirectory(folder.resolve("shop"));
        Files.writeString(shop.resolve("industry.properties"), "name=Shop\n");
        Files.writeString(shop.resolve("accounts.csv"), HEADER
                + "40300,Sales,Income,Sales - retail,XYZ\n");

        assertThatThrownBy(() -> new ResourceChartTemplates(folder))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("accounts.csv:2")
                .hasMessageContaining("Unknown currency XYZ");
    }

    @Test
    void aMistakeNamesTheFileAndLine(@TempDir Path folder) throws IOException {
        Files.writeString(folder.resolve("common.csv"), HEADER);
        Path shop = Files.createDirectory(folder.resolve("shop"));
        Files.writeString(shop.resolve("industry.properties"), "name=Shop\n");
        Files.writeString(shop.resolve("accounts.csv"), HEADER
                + "40300,Sales,Income,Sales - retail\n"
                + "40400,Oops,Income,No such detail\n");

        assertThatThrownBy(() -> new ResourceChartTemplates(folder))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("accounts.csv:3")
                .hasMessageContaining("No such detail");
    }

    @Test
    void aChartCanBeMadeFromExistingAccountsWithParentsAndOtherCurrencies() {
        Account travel = Account.create(new AccountId("61400"), DetailType.Expenses.TRAVEL, "Travel", PHP);
        Account flights = Account.create(new AccountId("61410"), DetailType.Expenses.TRAVEL, "Flights", PHP)
                .withParent(travel.id());
        Account dollars = Account.create(new AccountId("10300"), DetailType.CashAndCashEquivalents.SAVINGS, "USD", USD);

        ChartOfAccounts chart = charts.create(PHP, List.of(flights, dollars, travel));

        assertThat(chart.find(flights.id()).orElseThrow().parentId()).contains(travel.id());
        assertThat(chart.currencies()).contains(USD);
        assertThatThrownBy(() -> charts.create(PHP, List.of(flights)))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("not in the list");
    }
}
