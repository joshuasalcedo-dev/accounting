package io.joshuasalcedo.accounting.test;

import io.joshuasalcedo.accounting.application.AccountingPorts;
import io.joshuasalcedo.accounting.application.AccountingService;
import io.joshuasalcedo.accounting.application.ReportingService;
import io.joshuasalcedo.accounting.application.dto.AuditRecord;
import io.joshuasalcedo.accounting.application.dto.BusinessSetup;
import io.joshuasalcedo.accounting.application.dto.PostingRecipe;
import io.joshuasalcedo.accounting.application.dto.TransactionRecord;
import io.joshuasalcedo.accounting.domain.core.Tag;
import io.joshuasalcedo.accounting.domain.core.account.Account;
import io.joshuasalcedo.accounting.domain.core.account.AccountId;
import io.joshuasalcedo.accounting.domain.core.account.ChartOfAccountsId;
import io.joshuasalcedo.accounting.domain.core.account.DetailType;
import io.joshuasalcedo.accounting.domain.core.journal.JournalEntry;
import io.joshuasalcedo.accounting.domain.core.journal.JournalEvent;
import io.joshuasalcedo.accounting.domain.core.money.ExchangeRate;
import io.joshuasalcedo.accounting.infrastructure.AccountingStorage;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

import static io.joshuasalcedo.accounting.domain.core.money.FiatCurrency.PHP;
import static io.joshuasalcedo.accounting.domain.core.money.FiatCurrency.USD;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Recording business transactions from outside the bank feed: safely repeatable, by recipe, by whom. */
class RecordTest {

    private static final ChartOfAccountsId BOOKS = new ChartOfAccountsId(UUID.fromString("00000000-0000-4000-8000-0000000000cc"));
    private static final LocalDate JAN_10 = LocalDate.of(2026, 1, 10);
    private static final LocalDate JAN_31 = LocalDate.of(2026, 1, 31);
    private static final AccountId CASH = new AccountId("10200");
    private static final AccountId USD_SAVINGS = new AccountId("10300");
    private static final AccountId RECEIVABLE = new AccountId("11000");
    private static final AccountId PAYABLE = new AccountId("20000");
    private static final AccountId SALES = new AccountId("40000");
    private static final AccountId BANK_CHARGES = new AccountId("60100");
    private static final AccountId RENT = new AccountId("60800");

    private final List<AuditRecord> audited = new CopyOnWriteArrayList<>();
    private AccountingService accounting;
    private ReportingService reporting;

    @BeforeEach
    void setUp() {
        AccountingPorts ports = AccountingStorage.builder()
                .url("jdbc:h2:mem:record-" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1", "sa", "")
                .rates((from, to, date) -> Optional.of(ExchangeRate.of(from, to, "56", date)))
                .audit(audited::add)
                .connect();
        accounting = new AccountingService(ports);
        reporting = new ReportingService(ports);
        accounting.setUpBooks(new BusinessSetup(BOOKS, PHP, "general", Set.of(USD)));
    }

    @AfterEach
    void tearDown() {
        accounting.close();
    }

    @Test
    void recordingTheSameKeyTwiceBooksItOnce() {
        TransactionRecord invoice = TransactionRecord.of("invoice-INV-0042", JAN_10, "Invoice INV-0042",
                TransactionRecord.Line.debit(RECEIVABLE, new BigDecimal("1500.00")),
                TransactionRecord.Line.credit(SALES, new BigDecimal("1500.00"))).withReference("INV-0042");

        JournalEntry first = accounting.record(BOOKS, invoice);
        JournalEntry again = accounting.record(BOOKS, invoice);

        assertThat(again.id()).isEqualTo(first.id());
        assertThat(reporting.balance(BOOKS, RECEIVABLE, JAN_31)).isEqualByComparingTo("1500.00");
        assertThat(reporting.entriesByReference(BOOKS, "INV-0042")).hasSize(1);
        assertThat(accounting.recorded(BOOKS, "invoice-INV-0042")).map(JournalEntry::id).contains(first.id());
        assertThat(accounting.recorded(BOOKS, "invoice-INV-9999")).isEmpty();
    }

    @Test
    void aRecipeTurnsAmountsIntoAnEntryAndLeavesOutZeroLines() {
        PostingRecipe bill = PostingRecipe.parse("bill",
                "DEBIT 60800 rent\nDEBIT 60100 fee\nCREDIT 20000 total");

        accounting.record(BOOKS, bill.apply("bill-B-7", JAN_10, "Office rent, January",
                Map.of("rent", new BigDecimal("20000.00"), "fee", new BigDecimal("150.00"), "total", new BigDecimal("20150.00")),
                Tag.of("department", "ops")));
        JournalEntry noFee = accounting.record(BOOKS, bill.apply("bill-B-8", JAN_31, "Office rent, February",
                Map.of("rent", new BigDecimal("20000.00"), "fee", BigDecimal.ZERO, "total", new BigDecimal("20000.00"))));

        assertThat(bill.toString()).isEqualTo("bill: DEBIT 60800 rent; DEBIT 60100 fee; CREDIT 20000 total");
        assertThat(noFee.lines()).hasSize(2);
        assertThat(reporting.balance(BOOKS, PAYABLE, JAN_31)).isEqualByComparingTo("40150.00");
        assertThat(reporting.balance(BOOKS, BANK_CHARGES, JAN_31, Tag.of("department", "ops"))).isEqualByComparingTo("150.00");
        assertThatThrownBy(() -> bill.apply("bill-B-9", JAN_31, "Missing", Map.of("rent", BigDecimal.ONE)))
                .hasMessageContaining("needs the amount 'fee'");
        assertThatThrownBy(() -> PostingRecipe.parse("bad", "DEBIT 60800 rent; DEBIT 60100 fee"))
                .hasMessageContaining("a debit and a credit");
    }

    @Test
    void aForeignAccountsLineIsInItsOwnCurrency() {
        accounting.addAccount(BOOKS, Account.create(USD_SAVINGS, DetailType.CashAndCashEquivalents.SAVINGS, "USD Savings", USD));

        accounting.record(BOOKS, TransactionRecord.of("deposit-1", JAN_10, "Customer pays in dollars",
                TransactionRecord.Line.debit(USD_SAVINGS, new BigDecimal("100.00")),
                TransactionRecord.Line.credit(SALES, new BigDecimal("5600.00"))));

        assertThat(reporting.foreignBalance(BOOKS, USD_SAVINGS, JAN_31)).isEqualByComparingTo("100.00");
        assertThat(reporting.balance(BOOKS, USD_SAVINGS, JAN_31)).isEqualByComparingTo("5600.00");
    }

    @Test
    void aRecordThatCannotBeBookedBooksNothing() {
        assertThatThrownBy(() -> accounting.record(BOOKS, TransactionRecord.of("bad-1", JAN_10, "Unbalanced",
                TransactionRecord.Line.debit(RENT, new BigDecimal("10.00")),
                TransactionRecord.Line.credit(CASH, new BigDecimal("9.00")))))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("Not balanced");
        assertThatThrownBy(() -> accounting.record(BOOKS, TransactionRecord.of("bad-2", JAN_10, "No such account",
                TransactionRecord.Line.debit(new AccountId("69999"), BigDecimal.TEN),
                TransactionRecord.Line.credit(CASH, BigDecimal.TEN))))
                .hasMessageContaining("not in the chart");
        assertThatThrownBy(() -> TransactionRecord.of(" ", JAN_10, "No key",
                TransactionRecord.Line.debit(RENT, BigDecimal.TEN), TransactionRecord.Line.credit(CASH, BigDecimal.TEN)))
                .isInstanceOf(IllegalArgumentException.class);

        assertThat(accounting.recorded(BOOKS, "bad-1")).isEmpty();
        assertThat(reporting.balance(BOOKS, CASH, JAN_31)).isEqualByComparingTo("0");
    }

    @Test
    void theAuditSaysWhoMadeEachChange() throws InterruptedException {
        AccountingService joshua = accounting.actingAs("joshua");
        var chart = reporting.chartOfAccounts(BOOKS);   // money in the bank first: a bank account can't go below zero
        accounting.postEntry(BOOKS, JournalEntry.create(chart, JAN_10, "Owner puts money in")
                .debit(chart.find(CASH).orElseThrow(), new BigDecimal("20000.00"))
                .credit(chart.find(new AccountId("30000")).orElseThrow(), new BigDecimal("20000.00")));

        joshua.record(BOOKS, TransactionRecord.of("rent-jan", JAN_10, "Rent",
                TransactionRecord.Line.debit(RENT, new BigDecimal("20000.00")),
                TransactionRecord.Line.credit(CASH, new BigDecimal("20000.00"))));

        Instant until = Instant.now().plus(Duration.ofSeconds(5));
        while (audited.stream().noneMatch(r -> r.useCase().equals("record transaction")) && Instant.now().isBefore(until)) {
            Thread.sleep(10); // the audit is posted in the background
        }
        AuditRecord rent = audited.stream().filter(r -> r.useCase().equals("record transaction")).findFirst().orElseThrow();
        assertThat(rent.actor()).isEqualTo("joshua");
        assertThat(rent.events()).singleElement().isInstanceOf(JournalEvent.EntryPosted.class);
        assertThat(audited).filteredOn(r -> r.useCase().equals("set up books")).allSatisfy(r -> assertThat(r.actor()).isEqualTo("system"));
        assertThat(joshua.actor()).isEqualTo("joshua");
        assertThatThrownBy(() -> accounting.actingAs(" ")).isInstanceOf(IllegalArgumentException.class);
    }
}
