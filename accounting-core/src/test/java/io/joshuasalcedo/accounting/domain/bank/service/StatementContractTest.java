package io.joshuasalcedo.accounting.domain.bank.service;

import io.joshuasalcedo.accounting.domain.bank.review.ImportResult;
import io.joshuasalcedo.accounting.domain.bank.statement.BankStatement;
import io.joshuasalcedo.accounting.domain.bank.statement.StatementLine;
import io.joshuasalcedo.accounting.domain.bank.statement.StatementProblem;
import io.joshuasalcedo.accounting.domain.bank.statement.StatementReader;
import io.joshuasalcedo.accounting.domain.Side;
import io.joshuasalcedo.accounting.domain.bank.entity.BankAccount;
import io.joshuasalcedo.accounting.domain.bank.entity.BankTransaction;
import io.joshuasalcedo.accounting.domain.core.account.AccountId;
import io.joshuasalcedo.accounting.domain.core.account.ChartOfAccounts;
import io.joshuasalcedo.accounting.domain.TestCharts;
import io.joshuasalcedo.accounting.domain.core.money.FiatCurrency;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import static io.joshuasalcedo.accounting.domain.core.money.FiatCurrency.PHP;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The import contract: what every importer must produce, and the checks that prove it read the
 * statement right. The layouts below copy the shapes of real exports (BDO, BPI, Maya, GoTyme) with
 * made-up numbers.
 */
class StatementContractTest {

    private static final LocalDate NOV_1 = LocalDate.of(2026, 11, 1);
    private static final LocalDate NOV_2 = LocalDate.of(2026, 11, 2);
    private static final LocalDate NOV_3 = LocalDate.of(2026, 11, 3);

    private final StatementCheck check = new StatementCheck();
    private final BankStatementImport importer = new BankStatementImport();
    private ChartOfAccounts chart;
    private BankAccount bdo;

    @BeforeEach
    void setUp() {
        chart = TestCharts.general(PHP);
        bdo = BankAccount.create(chart.id(), new AccountId("10200"), "BDO", null, "Joshua Salcedo", "1234");
    }

    // ---- the bank's Debit/Credit columns are the other way round from the ledger's

    @Test
    void aStatementDebitIsMoneyOutAndPostsAsACreditToTheBank() {
        StatementLine withdrawal = StatementLine.fromStatementColumns(NOV_1, new BigDecimal("1,200.00".replace(",", "")),
                null, "ATM WITHDRAWAL", null);
        StatementLine deposit = StatementLine.fromStatementColumns(NOV_1, null, new BigDecimal("25000"), "SALARY", null);

        assertThat(withdrawal.amount()).isEqualByComparingTo("-1200");
        assertThat(deposit.amount()).isEqualByComparingTo("25000");

        BankTransaction out = importer.importLines(chart, bdo, List.of(withdrawal), ImportedKeys.none()).imported().getFirst();
        assertThat(out.side()).isEqualTo(Side.CREDIT);
    }

    // ---- running balances prove the import

    @Test
    void aStatementWhoseBalancesFollowFromTheAmountsHasNoProblems() {
        BankStatement bdoStyle = new BankStatement("BDO CSV", PHP, NOV_1, NOV_3, new BigDecimal("10000"), new BigDecimal("33800"),
                List.of(line(NOV_1, "25000", "35000", "SALARY"),
                        line(NOV_2, "-1200", "33800", "GRAB*RIDE")));

        assertThat(check.check(bdoStyle, PHP)).isEmpty();
    }

    @Test
    void newestFirstStatementsAreUnderstoodToo() {
        BankStatement bpiStyle = new BankStatement("BPI export", null, null, null, new BigDecimal("10000"), null,
                List.of(line(NOV_2, "-1200", "33800", "GRAB*RIDE"),
                        line(NOV_1, "25000", "35000", "SALARY")));

        assertThat(check.check(bpiStyle, PHP)).isEmpty();
    }

    @Test
    void aWrongSignOrAMissingLineIsCaughtAtTheLineItHappens() {
        BankStatement misread = new BankStatement("Maya", null, null, null, new BigDecimal("10000"), null,
                List.of(line(NOV_1, "25000", "35000", "SALARY"),
                        line(NOV_2, "1200", "33800", "GRAB*RIDE"),   // read as money in, really money out
                        line(NOV_3, "-800", "33000", "MERALCO")));

        List<StatementProblem> problems = check.check(misread, PHP);

        assertThat(problems).singleElement().satisfies(p -> {
            assertThat(p.line()).isEqualTo(2);
            assertThat(p.message()).contains("33800").contains("36200");
        });
    }

    @Test
    void theClosingBalanceMustBeReached() {
        BankStatement shortStatement = new BankStatement("GoTyme", null, null, null, new BigDecimal("10000"),
                new BigDecimal("40000"), List.of(line(NOV_1, "25000", null, "SALARY")));

        assertThat(check.check(shortStatement, PHP)).singleElement()
                .satisfies(p -> assertThat(p.toString()).startsWith("Statement:").contains("40000"));
    }

    @Test
    void currencyDecimalsAndPeriodAreChecked() {
        BankStatement wrong = new BankStatement("Wise AUD", FiatCurrency.AUD, NOV_2, NOV_3, null, null,
                List.of(StatementLine.of(NOV_1, "10.005", "FEE")));

        assertThat(check.check(wrong, PHP)).extracting(StatementProblem::line).containsExactly(0, 1, 1);
    }

    // ---- importing a statement

    @Test
    void aCleanStatementImportsAndOneWithProblemsImportsNothing() {
        List<BankTransaction> saved = new ArrayList<>();
        ImportedKeys alreadyImported = (id, key) -> saved.stream().anyMatch(t -> t.importKey().equals(key));
        BankStatement good = new BankStatement("BDO CSV", PHP, null, null, new BigDecimal("10000"), null,
                List.of(line(NOV_1, "25000", "35000", "SALARY"), line(NOV_2, "-1200", "33800", "GRAB*RIDE")));
        BankStatement bad = new BankStatement("BDO CSV", PHP, null, null, new BigDecimal("10000"), null,
                List.of(line(NOV_1, "25000", "99999", "SALARY")));

        ImportResult ok = importer.importStatement(chart, bdo, good, alreadyImported);
        ImportResult refused = importer.importStatement(chart, bdo, bad, alreadyImported);

        assertThat(ok.hasProblems()).isFalse();
        assertThat(ok.imported()).hasSize(2);
        assertThat(refused.hasProblems()).isTrue();
        assertThat(refused.imported()).isEmpty();
    }

    // ---- the line contract itself

    @Test
    void theContractRejectsWhatCannotBeRight() {
        assertThatThrownBy(() -> StatementLine.of(NOV_1, "0", "NOTHING")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new StatementLine(NOV_1, BigDecimal.TEN, null, "X", null, null, null, null,
                new BigDecimal("-1"), null, null, null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new StatementLine(NOV_1, BigDecimal.TEN, null, "X", null, null, null, null,
                null, new BigDecimal("5"), null, null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new BankStatement("x", null, NOV_3, NOV_1, null, null, List.of()))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void aReaderPortTurnsAnyFileIntoTheContract() {
        StatementReader fake = file -> BankStatement.of(file.name(), List.of(StatementLine.of(NOV_1, "-50", "COFFEE")));

        BankStatement statement = fake.read(new StatementReader.StatementFile("BDO March.csv", new byte[]{1, 2, 3}));

        assertThat(statement.source()).isEqualTo("BDO March.csv");
        assertThat(statement.lines()).hasSize(1);
    }

    private static StatementLine line(LocalDate date, String amount, String balance, String description) {
        StatementLine line = StatementLine.of(date, amount, description);
        return balance == null ? line : line.withRunningBalance(new BigDecimal(balance));
    }
}
