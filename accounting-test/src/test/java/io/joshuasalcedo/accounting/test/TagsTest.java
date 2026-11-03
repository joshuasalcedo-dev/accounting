package io.joshuasalcedo.accounting.test;

import io.joshuasalcedo.accounting.application.AccountingPorts;
import io.joshuasalcedo.accounting.application.AccountingService;
import io.joshuasalcedo.accounting.application.ReportingService;
import io.joshuasalcedo.accounting.application.dto.AddBankAccountCommand;
import io.joshuasalcedo.accounting.application.dto.BusinessSetup;
import io.joshuasalcedo.accounting.domain.bank.entity.BankAccount;
import io.joshuasalcedo.accounting.domain.bank.rule.EntryTemplate;
import io.joshuasalcedo.accounting.domain.bank.statement.StatementLine;
import io.joshuasalcedo.accounting.domain.core.Tag;
import io.joshuasalcedo.accounting.domain.core.account.AccountId;
import io.joshuasalcedo.accounting.domain.core.account.ChartOfAccounts;
import io.joshuasalcedo.accounting.domain.core.account.ChartOfAccountsId;
import io.joshuasalcedo.accounting.domain.core.journal.JournalEntry;
import io.joshuasalcedo.accounting.infrastructure.AccountingStorage;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static io.joshuasalcedo.accounting.domain.core.money.FiatCurrency.PHP;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Tags: an agent selling for two principals, booked the pass-through way (gross to Due to
 * principals, then the commission out of it into income), and reported per principal.
 */
class TagsTest {

    private static final ChartOfAccountsId BOOKS = new ChartOfAccountsId(UUID.fromString("00000000-0000-4000-8000-0000000000bb"));
    private static final LocalDate JAN_10 = LocalDate.of(2026, 1, 10);
    private static final LocalDate JAN_31 = LocalDate.of(2026, 1, 31);
    private static final AccountId CASH = new AccountId("10200");
    private static final AccountId DUE_TO_PRINCIPALS = new AccountId("22900");
    private static final AccountId COMMISSION_INCOME = new AccountId("40300");
    private static final AccountId BANK_CHARGES = new AccountId("60100");
    private static final Tag ACME = Tag.of("principal", "acme");
    private static final Tag BETA = Tag.of("principal", "beta");

    private AccountingService accounting;
    private ReportingService reporting;

    @BeforeEach
    void setUp() {
        AccountingPorts ports = AccountingStorage.builder()
                .url("jdbc:h2:mem:tags-" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1", "sa", "")
                .schema("accounting")
                .connect();
        accounting = new AccountingService(ports);
        reporting = new ReportingService(ports);
        accounting.setUpBooks(new BusinessSetup(BOOKS, PHP, "commission-agency", Set.of()));
        agentSale("Acme sale", "10000.00", "1500.00", ACME);
        agentSale("Beta sale", "4000.00", "400.00", BETA);
        agentSale("Acme sale", "2000.00", "300.00", ACME);
    }

    @AfterEach
    void tearDown() {
        accounting.close();
    }

    @Test
    void anAccountIsReportedPerTagValue() {
        Map<String, BigDecimal> owed = reporting.balancesByTag(BOOKS, DUE_TO_PRINCIPALS, "principal", JAN_31);

        assertThat(owed).containsOnlyKeys("acme", "beta");
        assertThat(owed.get("acme")).isEqualByComparingTo("10200.00"); // 12,000 collected - 1,800 commission
        assertThat(owed.get("beta")).isEqualByComparingTo("3600.00");
        assertThat(reporting.balance(BOOKS, DUE_TO_PRINCIPALS, JAN_31)).isEqualByComparingTo("13800.00");
        assertThat(reporting.tagValues(BOOKS, "principal")).containsExactly("acme", "beta");
    }

    @Test
    void anIncomeStatementCanBeForOneTagValue() {
        assertThat(reporting.incomeStatement(BOOKS, JAN_10, JAN_31, ACME).netIncome()).isEqualByComparingTo("1800.00");
        assertThat(reporting.incomeStatement(BOOKS, JAN_10, JAN_31, BETA).netIncome()).isEqualByComparingTo("400.00");
        assertThat(reporting.incomeStatement(BOOKS, JAN_10, JAN_31).netIncome()).isEqualByComparingTo("2200.00");
        assertThat(reporting.trialBalance(BOOKS, JAN_31, ACME).isBalanced()).isTrue();
    }

    @Test
    void tagsAreStoredWithEveryLineAndAVoidTakesThemBackOut() {
        JournalEntry beta = reporting.journal(BOOKS, JAN_10, JAN_10).stream()
                .filter(e -> e.lines().stream().anyMatch(l -> l.tags().contains(BETA))).findFirst().orElseThrow();

        assertThat(beta.lines()).allSatisfy(line -> assertThat(line.tag("principal")).contains("beta"));
        accounting.voidEntry(BOOKS, beta.id(), JAN_31, "Wrong principal");

        assertThat(reporting.balancesByTag(BOOKS, DUE_TO_PRINCIPALS, "principal", JAN_31).get("beta")).isEqualByComparingTo("0");
        assertThat(reporting.verifyBalances(BOOKS).isCorrect()).isTrue();
    }

    @Test
    void aLinesOwnTagWinsOverTheEntrysAndABankLineCanBeTagged() {
        ChartOfAccounts chart = reporting.chartOfAccounts(BOOKS);
        JournalEntry mixed = JournalEntry.create(chart, JAN_10, "Shared cost")
                .tagAll(ACME, Tag.of("campaign", "launch"))
                .debit(chart.find(BANK_CHARGES).orElseThrow(), new BigDecimal("50.00"), BETA)
                .credit(chart.find(CASH).orElseThrow(), new BigDecimal("50.00"));
        accounting.postEntry(BOOKS, mixed);
        BankAccount bdo = accounting.addBankAccount(BOOKS, new AddBankAccountCommand(CASH, "BDO", null, "Agency", "1234"));
        accounting.importLines(bdo.id(), List.of(new StatementLine(JAN_10, new BigDecimal("-15.00"), "SERVICE FEE", "R1")));

        accounting.addTransaction(reporting.reviewQueue(bdo.id()).getFirst().transaction().id(),
                EntryTemplate.to(BANK_CHARGES), ACME);

        JournalEntry stored = reporting.journalEntry(mixed.id()).orElseThrow();
        assertThat(stored.lines().get(0).tags()).containsExactly(Tag.of("campaign", "launch"), BETA);
        assertThat(stored.lines().get(1).tags()).containsExactly(Tag.of("campaign", "launch"), ACME);
        assertThat(reporting.balance(BOOKS, BANK_CHARGES, JAN_31, ACME)).isEqualByComparingTo("15.00");
        assertThat(reporting.balance(BOOKS, BANK_CHARGES, JAN_31, BETA)).isEqualByComparingTo("50.00");
    }

    @Test
    void theTaggedTotalsAreCheckedAndRebuiltWithTheRest() {
        accounting.rebuildBalances(BOOKS);

        assertThat(reporting.verifyBalances(BOOKS).isCorrect()).isTrue();
        assertThat(reporting.balancesByTag(BOOKS, DUE_TO_PRINCIPALS, "principal", JAN_31).get("acme"))
                .isEqualByComparingTo("10200.00");
    }

    @Test
    void tagsAreCheckedWhenMade() {
        assertThat(Tag.parse("principal=acme")).isEqualTo(ACME);
        assertThatThrownBy(() -> Tag.of("Principal", "x")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Tag.of("principal", " ")).isInstanceOf(IllegalArgumentException.class);
    }

    // ---- helpers

    /** The pass-through way: the gross is owed to the principal, then the commission moves into income. */
    private void agentSale(String description, String gross, String commission, Tag principal) {
        ChartOfAccounts chart = reporting.chartOfAccounts(BOOKS);
        accounting.postEntry(BOOKS, JournalEntry.create(chart, JAN_10, description)
                .tagAll(principal)
                .debit(chart.find(CASH).orElseThrow(), new BigDecimal(gross))
                .credit(chart.find(DUE_TO_PRINCIPALS).orElseThrow(), new BigDecimal(gross))
                .debit(chart.find(DUE_TO_PRINCIPALS).orElseThrow(), new BigDecimal(commission))
                .credit(chart.find(COMMISSION_INCOME).orElseThrow(), new BigDecimal(commission)));
    }
}
