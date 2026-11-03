package io.joshuasalcedo.accounting.domain.bank.reconciliation;

import io.joshuasalcedo.accounting.domain.bank.service.ReconciledEntries;
import io.joshuasalcedo.accounting.domain.bank.service.ReconciliationService;
import io.joshuasalcedo.accounting.domain.bank.entity.BankAccount;
import io.joshuasalcedo.accounting.domain.bank.entity.BankTransaction;
import io.joshuasalcedo.accounting.domain.bank.rule.EntryTemplate;
import io.joshuasalcedo.accounting.domain.bank.service.BankReviewService;
import io.joshuasalcedo.accounting.domain.core.account.Account;
import io.joshuasalcedo.accounting.domain.core.account.AccountId;
import io.joshuasalcedo.accounting.domain.core.account.ChartOfAccounts;
import io.joshuasalcedo.accounting.domain.TestCharts;
import io.joshuasalcedo.accounting.domain.core.account.DetailType;
import io.joshuasalcedo.accounting.domain.core.journal.JournalEntry;
import io.joshuasalcedo.accounting.domain.core.journal.JournalEntryId;
import io.joshuasalcedo.accounting.domain.core.ledger.Ledger;
import io.joshuasalcedo.accounting.domain.core.money.ExchangeRate;
import io.joshuasalcedo.accounting.domain.core.money.ExchangeRates;
import io.joshuasalcedo.accounting.domain.core.service.JournalService;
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

class ReconciliationTest {

    private static final LocalDate OCT_1 = LocalDate.of(2026, 10, 1);
    private static final LocalDate OCT_15 = LocalDate.of(2026, 10, 15);
    private static final LocalDate OCT_28 = LocalDate.of(2026, 10, 28);
    private static final LocalDate OCT_31 = LocalDate.of(2026, 10, 31);
    private static final LocalDate NOV_5 = LocalDate.of(2026, 11, 5);
    private static final LocalDate NOV_30 = LocalDate.of(2026, 11, 30);
    private static final AccountId CASH_IN_BANK = new AccountId("10200");
    private static final AccountId USD_SAVINGS = new AccountId("10300");
    private static final AccountId GCASH = new AccountId("10400");
    private static final AccountId OWNERS_EQUITY = new AccountId("30000");
    private static final AccountId SALES = new AccountId("40000");
    private static final AccountId BANK_CHARGES = new AccountId("60100");
    private static final AccountId RENT = new AccountId("60800");
    private static final ExchangeRates NO_RATES = (from, to, date) -> Optional.empty();

    private final ReconciliationService reconciling = new ReconciliationService();
    private final BankReviewService review = new BankReviewService();
    private final List<JournalEntry> books = new ArrayList<>();
    private final List<Reconciliation> stored = new ArrayList<>();
    private final ReconciledEntries reconciled = entryId -> stored.stream()
            .filter(r -> r.isCompleted() && r.isCleared(entryId)).toList();
    private ChartOfAccounts chart;
    private BankAccount bdo;
    private BankAccount gcash;

    // October: opening 50,000; payout +15,000 and fee -50 came from the bank feed;
    // rent check -2,000 was written by hand and has not reached the bank yet.
    private JournalEntry opening;
    private JournalEntry rentCheck;
    private BankTransaction payout;
    private BankTransaction fee;

    @BeforeEach
    void setUp() {
        chart = TestCharts.general(PHP);
        chart.add(Account.create(GCASH, DetailType.CashAndCashEquivalents.E_WALLET, "GCash", PHP));
        bdo = BankAccount.create(chart.id(), CASH_IN_BANK, "BDO", null, "Joshua Salcedo", "1234");
        gcash = BankAccount.create(chart.id(), GCASH, "GCash", null, "Joshua Salcedo", "0917");

        opening = post(JournalEntry.create(chart, OCT_1, "Opening balance")
                .debit(account(CASH_IN_BANK), new BigDecimal("50000"))
                .credit(account(OWNERS_EQUITY), new BigDecimal("50000")));
        payout = bdoLine(OCT_15, "15000", "PLATFORM PAYOUT");
        add(bdo, payout, SALES);
        fee = bdoLine(OCT_28, "-50", "SERVICE FEE");
        add(bdo, fee, BANK_CHARGES);
        rentCheck = post(JournalEntry.create(chart, OCT_28, "Rent, check 1001")
                .debit(account(RENT), new BigDecimal("2000"))
                .credit(account(CASH_IN_BANK), new BigDecimal("2000")));
    }

    @Test
    void theFirstStatementBalancesWithTheBankFeedTickedForYou() {
        Reconciliation october = reconciling.start(chart, bdo, Optional.empty(), OCT_31, new BigDecimal("64950"));
        List<ReconciliationItem> candidates = reconciling.candidates(ledger(), bdo, october, reconciledFor(bdo));

        List<ReconciliationItem> ticked = reconciling.autoClear(october, candidates, List.of(payout, fee));

        assertThat(candidates).hasSize(4);
        assertThat(item(candidates, rentCheck.id()).amount()).isEqualByComparingTo("-2000");
        assertThat(ticked).extracting(ReconciliationItem::description).containsExactly("PLATFORM PAYOUT", "SERVICE FEE");
        assertThat(october.difference()).isEqualByComparingTo("50000");

        october.clear(item(candidates, opening.id()));
        assertThat(october.beginningBalance()).isEqualByComparingTo("0");
        assertThat(october.clearedDeposits()).isEqualByComparingTo("65000");
        assertThat(october.clearedPayments()).isEqualByComparingTo("-50");
        assertThat(october.difference()).isEqualByComparingTo("0");

        complete(october);

        assertThat(october.status()).isEqualTo(Reconciliation.Status.COMPLETED);
        assertThat(october.isCleared(rentCheck.id())).isFalse();
        assertThat(october.pullEvents()).last()
                .isInstanceOfSatisfying(ReconciliationEvent.ReconciliationCompleted.class,
                        e -> assertThat(e.clearedEntries()).containsExactlyInAnyOrder(
                                opening.id(), payout.entryId().orElseThrow(), fee.entryId().orElseThrow()));
    }

    @Test
    void theNextStatementStartsFromTheLastEndingBalanceAndCarriesUnclearedItems() {
        Reconciliation october = completedOctober();
        BankTransaction rentClears = bdoLine(NOV_5, "-2000", "CHECK 1001");
        review.match(chart, bdo, rentClears, rentCheck, entryId -> List.of());

        Reconciliation november = reconciling.start(chart, bdo, Optional.of(october), NOV_30, new BigDecimal("62950"));
        List<ReconciliationItem> candidates = reconciling.candidates(ledger(), bdo, november, reconciledFor(bdo));
        reconciling.autoClear(november, candidates, List.of(rentClears));

        assertThat(november.beginningBalance()).isEqualByComparingTo("64950");
        assertThat(november.previousStatementDate()).contains(OCT_31);
        assertThat(candidates).extracting(ReconciliationItem::entryId).containsExactly(rentCheck.id());
        assertThat(november.isBalanced()).isTrue();
    }

    @Test
    void itCannotFinishUntilTheDifferenceIsZero() {
        Reconciliation october = reconciling.start(chart, bdo, Optional.empty(), OCT_31, new BigDecimal("64950"));
        reconciling.autoClear(october, reconciling.candidates(ledger(), bdo, october, reconciledFor(bdo)), List.of(payout, fee));

        assertThatThrownBy(() -> complete(october))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("difference is 50000");
        assertThat(october.status()).isEqualTo(Reconciliation.Status.IN_PROGRESS);
    }

    @Test
    void anItemThatIsNotInTheBooksStopsTheFinish() {
        Reconciliation october = reconciling.start(chart, bdo, Optional.empty(), OCT_31, new BigDecimal("1000"));
        october.clear(new ReconciliationItem(JournalEntryId.newId(), OCT_15, "Made up", new BigDecimal("1000")));

        assertThatThrownBy(() -> complete(october))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("Made up");
    }

    @Test
    void statementsGoInOrderAndOneAtATime() {
        Reconciliation october = reconciling.start(chart, bdo, Optional.empty(), OCT_31, new BigDecimal("64950"));

        assertThatThrownBy(() -> reconciling.start(chart, bdo, Optional.of(october), NOV_30, BigDecimal.ZERO))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("not finished");
        assertThatThrownBy(() -> october.clear(new ReconciliationItem(JournalEntryId.newId(), NOV_5, "Late", BigDecimal.ONE)))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("after the statement date");

        Reconciliation done = completedOctober();
        assertThatThrownBy(() -> reconciling.start(chart, bdo, Optional.of(done), OCT_31, BigDecimal.ZERO))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("must end after");
        assertThatThrownBy(() -> reconciling.start(chart, gcash, Optional.of(done), NOV_30, BigDecimal.ZERO))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("another bank account");
    }

    @Test
    void theStatementCanBeCorrectedWhileInProgress() {
        Reconciliation october = reconciling.start(chart, bdo, Optional.empty(), OCT_31, new BigDecimal("1"));
        reconciling.autoClear(october, reconciling.candidates(ledger(), bdo, october, reconciledFor(bdo)), List.of(payout, fee));

        assertThatThrownBy(() -> october.changeStatement(OCT_15, BigDecimal.ONE))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("SERVICE FEE");
        october.changeStatement(OCT_31, new BigDecimal("14950"));
        assertThat(october.isBalanced()).isTrue();
    }

    @Test
    void reconciledEntriesAreLockedUntilTheReconciliationIsUndone() {
        Reconciliation october = completedOctober();
        JournalService journal = new JournalService();

        assertThatThrownBy(() -> journal.voidEntry(chart, opening, NOV_5, "Wrong", reconciled.asEntryLock()))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("reconciled on the statement ending 2026-10-31");
        JournalEntry feeEntry = entry(fee.entryId().orElseThrow());
        assertThatThrownBy(() -> review.reopen(chart, fee, feeEntry, NOV_5, "Wrong", reconciled.asEntryLock()))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("cannot be reopened");
        assertThat(fee.status()).isEqualTo(BankTransaction.Status.ADDED);

        reconciling.undo(october, Optional.of(october), "Fee was wrong");

        review.reopen(chart, fee, feeEntry, NOV_5, "Wrong", reconciled.asEntryLock());
        assertThat(fee.status()).isEqualTo(BankTransaction.Status.FOR_REVIEW);
        assertThat(october.status()).isEqualTo(Reconciliation.Status.IN_PROGRESS);
    }

    @Test
    void onlyTheLatestReconciliationCanBeUndone() {
        Reconciliation october = completedOctober();
        Reconciliation november = reconciling.start(chart, bdo, Optional.of(october), NOV_30, new BigDecimal("64950"));
        complete(november);

        assertThatThrownBy(() -> reconciling.undo(october, Optional.of(november), "x"))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("Only the latest");
        reconciling.undo(november, Optional.of(november), "Recheck");
        assertThat(november.isCompleted()).isFalse();
    }

    @Test
    void aTransferIsReconciledOnceByEachBankAccount() {
        BankTransaction toGcash = bdoLine(OCT_28, "-5000", "TO GCASH");
        JournalEntry transfer = review.transfer(chart, bdo, toGcash, gcash, NO_RATES).entry().orElseThrow();
        books.add(transfer);

        Reconciliation bdoOctober = reconciling.start(chart, bdo, Optional.empty(), OCT_31, new BigDecimal("59950"));
        reconciling.autoClear(bdoOctober, reconciling.candidates(ledger(), bdo, bdoOctober, reconciledFor(bdo)),
                List.of(payout, fee, toGcash));
        bdoOctober.clear(item(reconciling.candidates(ledger(), bdo, bdoOctober, reconciledFor(bdo)), opening.id()));
        complete(bdoOctober);

        Reconciliation gcashOctober = reconciling.start(chart, gcash, Optional.empty(), OCT_31, new BigDecimal("5000"));
        List<ReconciliationItem> gcashItems = reconciling.candidates(ledger(), gcash, gcashOctober, reconciledFor(gcash));

        assertThat(gcashItems).singleElement().satisfies(i -> {
            assertThat(i.entryId()).isEqualTo(transfer.id());
            assertThat(i.amount()).isEqualByComparingTo("5000");
        });
    }

    @Test
    void aDollarAccountIsReconciledInDollars() {
        chart.enableCurrency(USD);
        chart.add(Account.create(USD_SAVINGS, DetailType.CashAndCashEquivalents.SAVINGS, "USD Savings", USD));
        BankAccount dollars = BankAccount.create(chart.id(), USD_SAVINGS, "BDO Dollar", null, "Joshua Salcedo", "5678");
        BankTransaction wire = BankTransaction.imported(dollars, USD, OCT_15, new BigDecimal("300.00"), "WIRE IN", null, "u1");
        ExchangeRates rates = (from, to, date) -> Optional.of(ExchangeRate.of(from, to, "56", date));
        books.add(review.add(chart, dollars, wire, EntryTemplate.to(SALES), rates).entry().orElseThrow());

        Reconciliation october = reconciling.start(chart, dollars, Optional.empty(), OCT_31, new BigDecimal("300.00"));
        reconciling.autoClear(october, reconciling.candidates(ledger(), dollars, october, reconciledFor(dollars)), List.of(wire));

        assertThat(october.clearedDeposits()).isEqualByComparingTo("300.00");
        assertThat(october.isBalanced()).isTrue();
    }

    @Test
    void aStoredReconciliationComesBackTheSame() {
        Reconciliation october = completedOctober();

        Reconciliation restored = Reconciliation.restore(october.snapshot());

        assertThat(restored.snapshot()).isEqualTo(october.snapshot());
        assertThat(restored.pullEvents()).isEmpty();
    }

    // ---- helpers

    private Reconciliation completedOctober() {
        Reconciliation october = reconciling.start(chart, bdo, Optional.empty(), OCT_31, new BigDecimal("64950"));
        List<ReconciliationItem> candidates = reconciling.candidates(ledger(), bdo, october, reconciledFor(bdo));
        reconciling.autoClear(october, candidates, List.of(payout, fee));
        october.clear(item(candidates, opening.id()));
        complete(october);
        return october;
    }

    private void complete(Reconciliation reconciliation) {
        BankAccount bankAccount = reconciliation.bankAccountId().equals(bdo.id()) ? bdo : gcash;
        reconciling.complete(reconciliation, ledger(), bankAccount, reconciledFor(bankAccount));
        stored.add(reconciliation);
    }

    private BankTransaction bdoLine(LocalDate date, String amount, String description) {
        return BankTransaction.imported(bdo, PHP, date, new BigDecimal(amount), description, null, "k:" + description);
    }

    private void add(BankAccount bankAccount, BankTransaction transaction, AccountId to) {
        books.add(review.add(chart, bankAccount, transaction, EntryTemplate.to(to), NO_RATES).entry().orElseThrow());
    }

    private JournalEntry post(JournalEntry entry) {
        entry.post(chart);
        books.add(entry);
        return entry;
    }

    private JournalEntry entry(JournalEntryId id) {
        return books.stream().filter(e -> e.id().equals(id)).findFirst().orElseThrow();
    }

    private Ledger ledger() {
        return new Ledger(chart, books);
    }

    private Account account(AccountId id) {
        return chart.find(id).orElseThrow();
    }

    private static ReconciliationItem item(List<ReconciliationItem> items, JournalEntryId entryId) {
        return items.stream().filter(i -> i.entryId().equals(entryId)).findFirst().orElseThrow();
    }

    /** What a repository's findReconciledEntries gives: entries cleared by the bank account's completed reconciliations. */
    private Set<JournalEntryId> reconciledFor(BankAccount bank) {
        return stored.stream().filter(r -> r.isCompleted() && r.bankAccountId().equals(bank.id()))
                .flatMap(r -> r.clearedEntries().stream()).collect(java.util.stream.Collectors.toSet());
    }
}
