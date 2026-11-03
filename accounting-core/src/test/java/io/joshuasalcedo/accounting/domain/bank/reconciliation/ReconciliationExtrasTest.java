package io.joshuasalcedo.accounting.domain.bank.reconciliation;

import io.joshuasalcedo.accounting.domain.bank.service.ReconciledEntries;
import io.joshuasalcedo.accounting.domain.bank.service.ReconciliationService;
import io.joshuasalcedo.accounting.domain.Side;
import io.joshuasalcedo.accounting.domain.bank.entity.BankAccount;
import io.joshuasalcedo.accounting.domain.bank.entity.BankTransaction;
import io.joshuasalcedo.accounting.domain.bank.rule.EntryTemplate;
import io.joshuasalcedo.accounting.domain.bank.service.BankReviewService;
import io.joshuasalcedo.accounting.domain.bank.statement.BankStatement;
import io.joshuasalcedo.accounting.domain.bank.statement.StatementLine;
import io.joshuasalcedo.accounting.domain.core.account.Account;
import io.joshuasalcedo.accounting.domain.core.account.AccountId;
import io.joshuasalcedo.accounting.domain.core.account.ChartOfAccounts;
import io.joshuasalcedo.accounting.domain.TestCharts;
import io.joshuasalcedo.accounting.domain.core.journal.JournalEntry;
import io.joshuasalcedo.accounting.domain.core.journal.JournalEntryId;
import io.joshuasalcedo.accounting.domain.core.ledger.Ledger;
import io.joshuasalcedo.accounting.domain.core.money.ExchangeRates;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.Optional;

import static io.joshuasalcedo.accounting.domain.core.money.FiatCurrency.PHP;
import static io.joshuasalcedo.accounting.domain.core.money.FiatCurrency.USD;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Voided entries, adjustments for a leftover difference, and starting from an imported statement. */
class ReconciliationExtrasTest {

    private static final LocalDate OCT_15 = LocalDate.of(2026, 10, 15);
    private static final LocalDate OCT_20 = LocalDate.of(2026, 10, 20);
    private static final LocalDate OCT_31 = LocalDate.of(2026, 10, 31);
    private static final LocalDate NOV_5 = LocalDate.of(2026, 11, 5);
    private static final LocalDate NOV_30 = LocalDate.of(2026, 11, 30);
    private static final AccountId CASH_IN_BANK = new AccountId("10200");
    private static final AccountId SALES = new AccountId("40000");
    private static final AccountId RENT = new AccountId("60800");
    private static final AccountId DISCREPANCIES = new AccountId("90300");
    private static final ExchangeRates NO_RATES = (from, to, date) -> Optional.empty();

    private final ReconciliationService reconciling = new ReconciliationService();
    private final List<JournalEntry> books = new ArrayList<>();
    private final List<Reconciliation> stored = new ArrayList<>();
    private final ReconciledEntries reconciled = entryId -> stored.stream()
            .filter(r -> r.isCompleted() && r.isCleared(entryId)).toList();
    private ChartOfAccounts chart;
    private BankAccount bdo;
    private BankTransaction payout;

    @BeforeEach
    void setUp() {
        chart = TestCharts.general(PHP);
        bdo = BankAccount.create(chart.id(), CASH_IN_BANK, "BDO", null, "Joshua Salcedo", "1234");
        payout = BankTransaction.imported(bdo, PHP, OCT_15, new BigDecimal("15000"), "PAYOUT", null, "k1");
        books.add(new BankReviewService().add(chart, bdo, payout, EntryTemplate.to(SALES), NO_RATES).entry().orElseThrow());
    }

    // ---- voided entries

    @Test
    void aVoidedEntryAndItsReversalAreLeftOut() {
        JournalEntry wrongCheck = rentCheck(OCT_20, "3000");
        books.add(wrongCheck.voidEntry(chart, NOV_5, "Check torn up"));

        Reconciliation october = reconciling.start(chart, bdo, Optional.empty(), OCT_31, new BigDecimal("15000"));
        Reconciliation november = Reconciliation.start(bdo, Optional.empty(), NOV_30, BigDecimal.ZERO);

        assertThat(reconciling.candidates(ledger(), bdo, october, reconciledFor(bdo))).extracting(ReconciliationItem::description)
                .containsExactly("PAYOUT");
        assertThat(reconciling.candidates(ledger(), bdo, november, reconciledFor(bdo))).extracting(ReconciliationItem::description)
                .containsExactly("PAYOUT");
    }

    @Test
    void anItemVoidedAfterItWasTickedStopsTheFinish() {
        JournalEntry check = rentCheck(OCT_20, "3000");
        Reconciliation october = reconciling.start(chart, bdo, Optional.empty(), OCT_31, new BigDecimal("12000"));
        reconciling.candidates(ledger(), bdo, october, reconciledFor(bdo)).forEach(october::clear);
        assertThat(october.isBalanced()).isTrue();

        books.add(check.voidEntry(chart, OCT_31, "Wrong payee"));

        assertThatThrownBy(() -> reconciling.complete(october, ledger(), bdo, reconciledFor(bdo)))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("Rent, check 1001");
    }

    // ---- adjustment

    @Test
    void aSmallLeftoverDifferenceIsBookedAndTheReconciliationFinishes() {
        Reconciliation october = reconciling.start(chart, bdo, Optional.empty(), OCT_31, new BigDecimal("14995"));
        reconciling.autoClear(october, reconciling.candidates(ledger(), bdo, october, reconciledFor(bdo)), List.of(payout));
        assertThat(october.difference()).isEqualByComparingTo("-5");

        JournalEntry adjustment = reconciling.completeWithAdjustment(chart, october, ledger(), bdo, reconciledFor(bdo),
                DISCREPANCIES, NO_RATES).orElseThrow();
        books.add(adjustment);

        assertThat(october.isCompleted()).isTrue();
        assertThat(october.isCleared(adjustment.id())).isTrue();
        assertThat(adjustment.date()).isEqualTo(OCT_31);
        assertThat(adjustment.lines()).anySatisfy(l -> {
            assertThat(l.accountId()).isEqualTo(CASH_IN_BANK);
            assertThat(l.side()).isEqualTo(Side.CREDIT);
            assertThat(l.amount()).isEqualByComparingTo("5");
        });
        assertThat(ledger().balance(CASH_IN_BANK, OCT_31)).isEqualByComparingTo("14995");
        assertThat(ledger().balance(DISCREPANCIES, OCT_31)).isEqualByComparingTo("5");
    }

    @Test
    void noDifferenceNeedsNoAdjustment() {
        Reconciliation october = reconciling.start(chart, bdo, Optional.empty(), OCT_31, new BigDecimal("15000"));
        reconciling.autoClear(october, reconciling.candidates(ledger(), bdo, october, reconciledFor(bdo)), List.of(payout));

        assertThat(reconciling.completeWithAdjustment(chart, october, ledger(), bdo, reconciledFor(bdo), DISCREPANCIES, NO_RATES))
                .isEmpty();
        assertThat(october.isCompleted()).isTrue();
    }

    @Test
    void theAdjustmentNeedsAnotherBaseCurrencyAccountAndAnOpenPeriod() {
        Reconciliation october = reconciling.start(chart, bdo, Optional.empty(), OCT_31, new BigDecimal("14995"));
        reconciling.autoClear(october, reconciling.candidates(ledger(), bdo, october, reconciledFor(bdo)), List.of(payout));

        assertThatThrownBy(() -> reconciling.completeWithAdjustment(chart, october, ledger(), bdo, reconciledFor(bdo),
                CASH_IN_BANK, NO_RATES)).isInstanceOf(IllegalArgumentException.class);
        chart.closeBooksThrough(OCT_31);
        assertThatThrownBy(() -> reconciling.completeWithAdjustment(chart, october, ledger(), bdo, reconciledFor(bdo),
                DISCREPANCIES, NO_RATES)).isInstanceOf(IllegalStateException.class).hasMessageContaining("closed");
        assertThat(october.isCompleted()).isFalse();
    }

    // ---- starting from an imported statement

    @Test
    void theStatementGivesTheDateAndEndingBalance() {
        BankStatement statement = new BankStatement("BDO CSV", PHP, LocalDate.of(2026, 10, 1), OCT_31, null,
                new BigDecimal("15000"), List.of(StatementLine.of(OCT_15, "15000", "PAYOUT")));

        Reconciliation october = reconciling.startFromStatement(chart, bdo, Optional.empty(), statement);

        assertThat(october.statementDate()).isEqualTo(OCT_31);
        assertThat(october.endingBalance()).isEqualByComparingTo("15000");
    }

    @Test
    void withoutAClosingBalanceTheNewestRunningBalanceIsUsed() {
        BankStatement newestFirst = BankStatement.of("GCash export", List.of(
                StatementLine.of(OCT_31, "-500", "FEE").withRunningBalance(new BigDecimal("14500")),
                StatementLine.of(OCT_15, "15000", "PAYOUT").withRunningBalance(new BigDecimal("15000"))));
        BankStatement oneDay = BankStatement.of("GCash export", List.of(
                StatementLine.of(OCT_31, "-500", "FEE").withRunningBalance(new BigDecimal("14500")),
                StatementLine.of(OCT_31, "100", "IN").withRunningBalance(new BigDecimal("14600"))));

        Reconciliation october = reconciling.startFromStatement(chart, bdo, Optional.empty(), newestFirst);

        assertThat(october.statementDate()).isEqualTo(OCT_31);
        assertThat(october.endingBalance()).isEqualByComparingTo("14500");
        assertThatThrownBy(() -> reconciling.startFromStatement(chart, bdo, Optional.empty(), oneDay))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("no closing balance");
    }

    @Test
    void aStatementMustFollowOnFromTheLastReconciliation() {
        Reconciliation october = reconciling.start(chart, bdo, Optional.empty(), OCT_31, new BigDecimal("15000"));
        reconciling.autoClear(october, reconciling.candidates(ledger(), bdo, october, reconciledFor(bdo)), List.of(payout));
        reconciling.complete(october, ledger(), bdo, reconciledFor(bdo));
        BankStatement gap = new BankStatement("BDO CSV", PHP, LocalDate.of(2026, 11, 1), NOV_30,
                new BigDecimal("9000"), new BigDecimal("9000"), List.of());
        BankStatement dollars = new BankStatement("BDO CSV", USD, LocalDate.of(2026, 11, 1), NOV_30,
                null, new BigDecimal("15000"), List.of());

        assertThatThrownBy(() -> reconciling.startFromStatement(chart, bdo, Optional.of(october), gap))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("a statement may be missing");
        assertThatThrownBy(() -> reconciling.startFromStatement(chart, bdo, Optional.of(october), dollars))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("USD");
    }

    // ---- helpers

    private JournalEntry rentCheck(LocalDate date, String amount) {
        JournalEntry entry = JournalEntry.create(chart, date, "Rent, check 1001")
                .debit(account(RENT), new BigDecimal(amount))
                .credit(account(CASH_IN_BANK), new BigDecimal(amount));
        entry.post(chart);
        books.add(entry);
        return entry;
    }

    private Ledger ledger() {
        return new Ledger(chart, books);
    }

    private Account account(AccountId id) {
        return chart.find(id).orElseThrow();
    }

    /** What a repository's findReconciledEntries gives: entries cleared by the bank account's completed reconciliations. */
    private Set<JournalEntryId> reconciledFor(BankAccount bank) {
        return stored.stream().filter(r -> r.isCompleted() && r.bankAccountId().equals(bank.id()))
                .flatMap(r -> r.clearedEntries().stream()).collect(java.util.stream.Collectors.toSet());
    }
}
