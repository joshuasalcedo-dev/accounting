package io.joshuasalcedo.accounting.domain.bank.service;

import io.joshuasalcedo.accounting.domain.bank.review.ImportResult;
import io.joshuasalcedo.accounting.domain.bank.statement.StatementLine;
import io.joshuasalcedo.accounting.domain.bank.BankTransactionEvent;
import io.joshuasalcedo.accounting.domain.bank.entity.BankAccount;
import io.joshuasalcedo.accounting.domain.bank.entity.BankTransaction;
import io.joshuasalcedo.accounting.domain.core.account.Account;
import io.joshuasalcedo.accounting.domain.core.account.AccountId;
import io.joshuasalcedo.accounting.domain.core.account.ChartOfAccounts;
import io.joshuasalcedo.accounting.domain.TestCharts;
import io.joshuasalcedo.accounting.domain.core.account.DetailType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import static io.joshuasalcedo.accounting.domain.core.money.FiatCurrency.PHP;
import static io.joshuasalcedo.accounting.domain.core.money.FiatCurrency.USD;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class BankStatementImportTest {

    private static final LocalDate NOV_1 = LocalDate.of(2026, 11, 1);
    private static final LocalDate NOV_2 = LocalDate.of(2026, 11, 2);
    private static final AccountId BANK = new AccountId("10200");

    private final BankStatementImport importer = new BankStatementImport();
    private final List<BankTransaction> saved = new ArrayList<>(); // stands in for the repository
    private final ImportedKeys alreadyImported = (bankAccountId, key) -> saved.stream()
            .anyMatch(t -> t.bankAccountId().equals(bankAccountId) && t.importKey().equals(key));
    private ChartOfAccounts chart;
    private BankAccount bdo;

    private final List<StatementLine> novemberStatement = List.of(
            StatementLine.of(NOV_1, "25000.00", "SALARY CREDIT"),
            StatementLine.of(NOV_1, "-50.00", "COFFEE SHOP"),
            StatementLine.of(NOV_1, "-50.00", "COFFEE SHOP"), // a second, real coffee
            StatementLine.of(NOV_2, "-1200.00", "GRAB*RIDE MANILA"));

    @BeforeEach
    void setUp() {
        chart = TestCharts.general(PHP);
        bdo = BankAccount.create(chart.id(), BANK, "BDO", null, "Joshua Salcedo", "1234");
    }

    @Test
    void importsEveryLineForReview() {
        ImportResult result = importer.importLines(chart, bdo, novemberStatement, alreadyImported);

        assertThat(result.imported()).hasSize(4).allSatisfy(t -> {
            assertThat(t.status()).isEqualTo(BankTransaction.Status.FOR_REVIEW);
            assertThat(t.bankAccountId()).isEqualTo(bdo.id());
            assertThat(t.chartId()).isEqualTo(chart.id());
            assertThat(t.currency()).isEqualTo(PHP);
        });
        assertThat(result.skipped()).isEmpty();
        assertThat(result.imported().getFirst().isMoneyIn()).isTrue();
        assertThat(result.imported().get(3).isMoneyOut()).isTrue();
        assertThat(result.imported().getFirst().pullEvents()).singleElement()
                .isInstanceOf(BankTransactionEvent.BankTransactionImported.class);
    }

    @Test
    void twoIdenticalLinesOnTheSameDayAreBothKept() {
        ImportResult result = importer.importLines(chart, bdo, novemberStatement, alreadyImported);

        List<BankTransaction> coffees = result.imported().stream()
                .filter(t -> t.description().equals("COFFEE SHOP")).toList();
        assertThat(coffees).hasSize(2);
        assertThat(coffees.get(0).importKey()).isNotEqualTo(coffees.get(1).importKey());
    }

    @Test
    void importingTheSameStatementAgainAddsNothing() {
        saved.addAll(importer.importLines(chart, bdo, novemberStatement, alreadyImported).imported());

        ImportResult again = importer.importLines(chart, bdo, novemberStatement, alreadyImported);

        assertThat(again.imported()).isEmpty();
        assertThat(again.skipped()).hasSize(4);
    }

    @Test
    void anOverlappingStatementOnlyAddsTheNewLines() {
        saved.addAll(importer.importLines(chart, bdo, novemberStatement.subList(0, 2), alreadyImported).imported());

        ImportResult rest = importer.importLines(chart, bdo, novemberStatement, alreadyImported);

        assertThat(rest.imported()).extracting(BankTransaction::description)
                .containsExactly("COFFEE SHOP", "GRAB*RIDE MANILA");
        assertThat(rest.skipped()).hasSize(2);
    }

    @Test
    void theBanksReferenceIsTheKeyWhenItGivesOne() {
        List<StatementLine> lines = List.of(
                new StatementLine(NOV_1, new BigDecimal("-50"), "COFFEE SHOP", "TX-001"),
                new StatementLine(NOV_1, new BigDecimal("-50"), "COFFEE SHOP", "TX-001")); // repeated in the file

        ImportResult result = importer.importLines(chart, bdo, lines, alreadyImported);

        assertThat(result.imported()).singleElement().satisfies(t -> {
            assertThat(t.importKey()).isEqualTo("ref:TX-001");
            assertThat(t.bankReference()).contains("TX-001");
        });
        assertThat(result.skipped()).hasSize(1);
    }

    @Test
    void theSameLinesInAnotherBankAccountAreNotDuplicates() {
        saved.addAll(importer.importLines(chart, bdo, novemberStatement, alreadyImported).imported());
        BankAccount gcash = BankAccount.create(chart.id(), new AccountId("10100"), "GCash", null, "J", "0917");

        assertThat(importer.importLines(chart, gcash, novemberStatement, alreadyImported).imported()).hasSize(4);
    }

    @Test
    void transactionsAreInTheLedgerAccountsCurrency() {
        AccountId usdSavings = new AccountId("10300");
        chart.enableCurrency(USD);
        chart.add(Account.create(usdSavings, DetailType.CashAndCashEquivalents.SAVINGS, "USD Savings", USD));
        BankAccount dollars = BankAccount.create(chart.id(), usdSavings, "BDO", null, "J", "5678");

        ImportResult result = importer.importLines(chart, dollars,
                List.of(StatementLine.of(NOV_1, "100.25", "WIRE IN")), ImportedKeys.none());

        assertThat(result.imported().getFirst().currency()).isEqualTo(USD);
        assertThatThrownBy(() -> importer.importLines(chart, dollars,
                List.of(StatementLine.of(NOV_1, "100.255", "WIRE IN")), ImportedKeys.none()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("more decimals");
    }

    @Test
    void refusesABankAccountFromAnotherSetOfBooks() {
        ChartOfAccounts otherBooks = TestCharts.general(PHP);

        assertThatThrownBy(() -> importer.importLines(otherBooks, bdo, novemberStatement, alreadyImported))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("another set of books");
    }

    @Test
    void aStatementLineCannotBeZero() {
        assertThatThrownBy(() -> StatementLine.of(NOV_1, "0.00", "NOTHING"))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
