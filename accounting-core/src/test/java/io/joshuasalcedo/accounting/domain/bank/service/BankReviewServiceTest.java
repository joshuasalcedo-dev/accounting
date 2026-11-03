package io.joshuasalcedo.accounting.domain.bank.service;

import io.joshuasalcedo.accounting.domain.Side;
import io.joshuasalcedo.accounting.domain.bank.entity.BankAccount;
import io.joshuasalcedo.accounting.domain.bank.entity.BankTransaction;
import io.joshuasalcedo.accounting.domain.bank.rule.AutoAcceptPolicy;
import io.joshuasalcedo.accounting.domain.bank.rule.AutoAddScope;
import io.joshuasalcedo.accounting.domain.bank.rule.EntryTemplate;
import io.joshuasalcedo.accounting.domain.bank.rule.EntryTemplate.Share;
import io.joshuasalcedo.accounting.domain.bank.rule.ImportRule;
import io.joshuasalcedo.accounting.domain.bank.rule.ImportRuleEngine;
import io.joshuasalcedo.accounting.domain.bank.rule.ReviewSuggester;
import io.joshuasalcedo.accounting.domain.bank.rule.RuleAction;
import io.joshuasalcedo.accounting.domain.bank.rule.RuleCondition.DescriptionContains;
import io.joshuasalcedo.accounting.domain.bank.rule.Suggestion;
import io.joshuasalcedo.accounting.domain.core.account.Account;
import io.joshuasalcedo.accounting.domain.core.account.AccountId;
import io.joshuasalcedo.accounting.domain.core.account.ChartOfAccounts;
import io.joshuasalcedo.accounting.domain.core.account.DefaultChartOfAccounts;
import io.joshuasalcedo.accounting.domain.core.account.DetailType;
import io.joshuasalcedo.accounting.domain.core.journal.JournalEntry;
import io.joshuasalcedo.accounting.domain.core.journal.JournalLine;
import io.joshuasalcedo.accounting.domain.core.ledger.Ledger;
import io.joshuasalcedo.accounting.domain.core.money.ExchangeRate;
import io.joshuasalcedo.accounting.domain.core.money.ExchangeRates;
import io.joshuasalcedo.accounting.domain.core.service.EntryLock;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static io.joshuasalcedo.accounting.domain.core.money.FiatCurrency.PHP;
import static io.joshuasalcedo.accounting.domain.core.money.FiatCurrency.USD;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class BankReviewServiceTest {

    private static final LocalDate NOV_3 = LocalDate.of(2026, 11, 3);
    private static final LocalDate NOV_10 = LocalDate.of(2026, 11, 10);
    private static final AccountId CASH_IN_BANK = new AccountId("10200");
    private static final AccountId GCASH = new AccountId("10400");
    private static final AccountId USD_SAVINGS = new AccountId("10300");
    private static final AccountId OWNERS_EQUITY = new AccountId("30000");
    private static final AccountId SALES = new AccountId("40000");
    private static final AccountId BANK_CHARGES = new AccountId("60100");
    private static final AccountId TRAVEL = new AccountId("61400");

    private static final ExchangeRates NO_RATES = (from, to, date) -> Optional.empty();
    private static final ExchangeRates USD_AT_56 = (from, to, date) -> Optional.of(ExchangeRate.of(from, to, "56", date));

    private final BankReviewService review = new BankReviewService();
    private final List<JournalEntry> books = new ArrayList<>();
    private ChartOfAccounts chart;
    private BankAccount bdo;
    private BankAccount gcash;
    private BankAccount dollars;

    @BeforeEach
    void setUp() {
        chart = DefaultChartOfAccounts.create(PHP);
        chart.add(Account.create(GCASH, DetailType.CashAndCashEquivalents.E_WALLET, "GCash", PHP));
        chart.enableCurrency(USD);
        chart.add(Account.create(USD_SAVINGS, DetailType.CashAndCashEquivalents.SAVINGS, "USD Savings", USD));
        bdo = BankAccount.create(chart.id(), CASH_IN_BANK, "BDO", null, "Joshua Salcedo", "1234");
        gcash = BankAccount.create(chart.id(), GCASH, "GCash", null, "Joshua Salcedo", "0917");
        dollars = BankAccount.create(chart.id(), USD_SAVINGS, "BDO Dollar", null, "Joshua Salcedo", "5678");
    }

    // ---- add

    @Test
    void moneyOutDebitsTheTemplatesAccountAndCreditsTheBank() {
        BankTransaction ride = bdoLine("-1200", "GRAB*RIDE MANILA");

        BankReviewService.Reviewed done = review.add(chart, bdo, ride, EntryTemplate.to(TRAVEL), NO_RATES);
        JournalEntry entry = save(done);

        assertThat(ride.status()).isEqualTo(BankTransaction.Status.ADDED);
        assertThat(ride.entryId()).contains(entry.id());
        assertThat(entry.status()).isEqualTo(JournalEntry.Status.POSTED);
        assertThat(entry.description()).isEqualTo("GRAB*RIDE MANILA");
        assertThat(lineOn(entry, CASH_IN_BANK).side()).isEqualTo(Side.CREDIT);
        assertThat(lineOn(entry, TRAVEL).side()).isEqualTo(Side.DEBIT);
        assertThat(ledger().balance(TRAVEL, NOV_10)).isEqualByComparingTo("1200");
        assertThat(ledger().balance(CASH_IN_BANK, NOV_10)).isEqualByComparingTo("-1200");
    }

    @Test
    void moneyInWithASplitCreditsEachAccountItsShare() {
        BankTransaction payout = bdoLine("1000.01", "PLATFORM PAYOUT");

        JournalEntry entry = save(review.add(chart, bdo, payout,
                EntryTemplate.split("Platform payout", Share.of(SALES, "90"), Share.of(BANK_CHARGES, "10")), NO_RATES));

        assertThat(entry.description()).isEqualTo("Platform payout");
        assertThat(lineOn(entry, CASH_IN_BANK).side()).isEqualTo(Side.DEBIT);
        assertThat(lineOn(entry, SALES).amount()).isEqualByComparingTo("900.01");
        assertThat(lineOn(entry, BANK_CHARGES).amount()).isEqualByComparingTo("100.00");
        assertThat(entry.isBalanced()).isTrue();
    }

    @Test
    void refusesAccountsThatAreNotAvailableAndLeavesTheTransactionForReview() {
        BankTransaction ride = bdoLine("-1200", "GRAB");

        assertThatThrownBy(() -> review.add(chart, bdo, ride, EntryTemplate.to(CASH_IN_BANK), NO_RATES))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("bank's own account");
        assertThatThrownBy(() -> review.add(chart, bdo, ride, EntryTemplate.to(new AccountId("69999")), NO_RATES))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("not in the chart");
        chart.deactivate(TRAVEL);
        assertThatThrownBy(() -> review.add(chart, bdo, ride, EntryTemplate.to(TRAVEL), NO_RATES))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("inactive");

        assertThat(ride.status()).isEqualTo(BankTransaction.Status.FOR_REVIEW);
    }

    @Test
    void aClosedPeriodStopsTheAddAndNothingChanges() {
        BankTransaction ride = bdoLine("-1200", "GRAB");
        chart.closeBooksThrough(NOV_3);

        assertThatThrownBy(() -> review.add(chart, bdo, ride, EntryTemplate.to(TRAVEL), NO_RATES))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("closed");
        assertThat(ride.status()).isEqualTo(BankTransaction.Status.FOR_REVIEW);
    }

    @Test
    void cannotAddTwice() {
        BankTransaction ride = bdoLine("-1200", "GRAB");
        save(review.add(chart, bdo, ride, EntryTemplate.to(TRAVEL), NO_RATES));

        assertThatThrownBy(() -> review.add(chart, bdo, ride, EntryTemplate.to(TRAVEL), NO_RATES))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("reopen it first");
    }

    // ---- foreign currency bank accounts

    @Test
    void aDollarTransactionIsBookedInPesosAtTheDaysRate() {
        BankTransaction wireFee = dollarLine("-25.00", "WIRE FEE");

        JournalEntry entry = save(review.add(chart, dollars, wireFee, EntryTemplate.to(BANK_CHARGES), USD_AT_56));

        JournalLine bankLine = lineOn(entry, USD_SAVINGS);
        assertThat(bankLine.amount()).isEqualByComparingTo("1400.00");
        assertThat(bankLine.foreignAmount().orElseThrow().amount()).isEqualByComparingTo("25.00");
        assertThat(lineOn(entry, BANK_CHARGES).amount()).isEqualByComparingTo("1400.00");
        assertThat(ledger().foreignBalance(USD_SAVINGS, NOV_10)).isEqualByComparingTo("-25");
    }

    @Test
    void aSplitDollarTransactionStillBalancesInPesos() {
        BankTransaction payout = dollarLine("100.01", "PAYOUT");
        ExchangeRates odd = (from, to, date) -> Optional.of(ExchangeRate.of(from, to, "56.3333", date));

        JournalEntry entry = save(review.add(chart, dollars, payout,
                EntryTemplate.split(null, Share.of(SALES, "33.33"), Share.of(BANK_CHARGES, "66.67")), odd));

        assertThat(entry.isBalanced()).isTrue();
        assertThat(lineOn(entry, USD_SAVINGS).amount())
                .isEqualByComparingTo(lineOn(entry, SALES).amount().add(lineOn(entry, BANK_CHARGES).amount()));
    }

    @Test
    void aDollarTransactionNeedsARate() {
        assertThatThrownBy(() -> review.add(chart, dollars, dollarLine("-25", "FEE"), EntryTemplate.to(BANK_CHARGES), NO_RATES))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("No exchange rate");
    }

    // ---- transfers and matching

    @Test
    void aTransferIsOneEntryThatTheOtherBanksLineMatches() {
        BankTransaction outOfBdo = bdoLine("-5000", "TRANSFER TO GCASH");
        JournalEntry transfer = save(review.transfer(chart, bdo, outOfBdo, gcash, NO_RATES));
        BankTransaction intoGcash = BankTransaction.imported(gcash, PHP, NOV_3, new BigDecimal("5000"), "RECEIVED FROM BDO", null, "g1");
        List<BankTransaction> linked = new ArrayList<>(List.of(outOfBdo));

        review.match(chart, gcash, intoGcash, transfer, entryId -> linked);

        assertThat(transfer.description()).isEqualTo("Transfer to GCash **** 0917");
        assertThat(intoGcash.status()).isEqualTo(BankTransaction.Status.MATCHED);
        assertThat(intoGcash.entryId()).contains(transfer.id());
        assertThat(ledger().balance(GCASH, NOV_10)).isEqualByComparingTo("5000");
        assertThat(ledger().balance(CASH_IN_BANK, NOV_10)).isEqualByComparingTo("-5000");
    }

    @Test
    void matchingNeedsTheSameSideAndAmountAndOnlyOnceFromTheSameBank() {
        JournalEntry recorded = JournalEntry.create(chart, NOV_3, "Customer payment")
                .debit(account(CASH_IN_BANK), new BigDecimal("15000"))
                .credit(account(SALES), new BigDecimal("15000"));
        recorded.post(chart);
        BankTransaction payment = bdoLine("15000", "PAYMENT FROM ACME");

        assertThatThrownBy(() -> review.match(chart, bdo, bdoLine("14000", "PAYMENT"), recorded, LinkedBankTransactions.none()))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("no DEBIT of 14000");
        assertThatThrownBy(() -> review.match(chart, bdo, bdoLine("-15000", "PAYMENT"), recorded, LinkedBankTransactions.none()))
                .isInstanceOf(IllegalArgumentException.class);

        review.match(chart, bdo, payment, recorded, LinkedBankTransactions.none());
        BankTransaction sameAgain = bdoLine("15000", "PAYMENT FROM ACME");
        assertThatThrownBy(() -> review.match(chart, bdo, sameAgain, recorded, entryId -> List.of(payment)))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("already matched");
    }

    @Test
    void transfersNeedTwoAccountsInTheSameCurrency() {
        assertThatThrownBy(() -> review.transfer(chart, bdo, bdoLine("-100", "X"), bdo, NO_RATES))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> review.transfer(chart, bdo, bdoLine("-100", "X"), dollars, NO_RATES))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("same currency");
    }

    // ---- exclude and reopen

    @Test
    void excludeLeavesTheBooksAlone() {
        BankTransaction personal = bdoLine("-350", "GRABFOOD");

        review.exclude(personal, "Personal meal");

        assertThat(personal.status()).isEqualTo(BankTransaction.Status.EXCLUDED);
        assertThat(books).isEmpty();
    }

    @Test
    void reopeningAnAddedTransactionVoidsItsEntry() {
        BankTransaction ride = bdoLine("-1200", "GRAB");
        JournalEntry entry = save(review.add(chart, bdo, ride, EntryTemplate.to(TRAVEL), NO_RATES));

        BankReviewService.Reviewed reopened = review.reopen(chart, ride, entry, NOV_10, "Wrong account", EntryLock.none());
        books.add(reopened.entries().get(1));

        assertThat(ride.status()).isEqualTo(BankTransaction.Status.FOR_REVIEW);
        assertThat(entry.status()).isEqualTo(JournalEntry.Status.VOIDED);
        assertThat(ledger().balance(TRAVEL, NOV_10)).isEqualByComparingTo("0");

        save(review.add(chart, bdo, ride, EntryTemplate.to(BANK_CHARGES), NO_RATES));
        assertThat(ledger().balance(BANK_CHARGES, NOV_10)).isEqualByComparingTo("1200");
    }

    // ---- suggestions

    @Test
    void aPersonAcceptsASuggestion() {
        BankTransaction ride = bdoLine("-1200", "GRAB");
        Suggestion suggestion = Suggestion.add(ride, EntryTemplate.to(TRAVEL), Suggestion.Source.AI, "model", new BigDecimal("0.6"), false);

        save(review.accept(chart, bdo, ride, suggestion, NO_RATES));

        assertThat(ride.status()).isEqualTo(BankTransaction.Status.ADDED);
    }

    @Test
    void autoReviewAddsOnlyWhatThePolicyAndScopeAllow() {
        ImportRuleEngine engine = new ImportRuleEngine();
        ImportRule fees = rule("Bank fees", "fee", RuleAction.Categorize.to(BANK_CHARGES), true);
        ImportRule capital = rule("Owner top-up", "top up", RuleAction.Categorize.to(OWNERS_EQUITY), true);
        ImportRule rides = rule("Grab", "grab", RuleAction.Categorize.to(TRAVEL), false);
        ReviewSuggester rules = engine.suggester(List.of(fees, capital, rides));
        AutoAcceptPolicy policy = AutoAcceptPolicy.atLeast("0.95");

        BankReviewService.AutoReview fee = review.autoReview(chart, bdo, bdoLine("-50", "SERVICE FEE"), rules, policy, AutoAddScope.DEFAULT, NO_RATES);
        BankReviewService.AutoReview topUp = review.autoReview(chart, bdo, bdoLine("10000", "TOP UP FROM OWNER"), rules, policy, AutoAddScope.DEFAULT, NO_RATES);
        BankReviewService.AutoReview ride = review.autoReview(chart, bdo, bdoLine("-1200", "GRAB"), rules, policy, AutoAddScope.DEFAULT, NO_RATES);
        BankReviewService.AutoReview unknown = review.autoReview(chart, bdo, bdoLine("-99", "SOMETHING NEW"), rules, policy, AutoAddScope.DEFAULT, NO_RATES);

        assertThat(fee.waitsForReview()).isFalse();
        assertThat(fee.transaction().status()).isEqualTo(BankTransaction.Status.ADDED);
        assertThat(topUp.waitsForReview()).isTrue();               // equity is outside the auto scope
        assertThat(topUp.suggestion()).isPresent();
        assertThat(ride.waitsForReview()).isTrue();                // the rule is not trusted to auto-add
        assertThat(unknown.waitsForReview()).isTrue();
        assertThat(unknown.suggestion()).isEmpty();
    }

    @Test
    void autoReviewLeavesItForReviewWhenPostingWouldFail() {
        ImportRule fees = rule("Bank fees", "fee", RuleAction.Categorize.to(BANK_CHARGES), true);
        chart.closeBooksThrough(NOV_10);

        BankReviewService.AutoReview fee = review.autoReview(chart, bdo, bdoLine("-50", "SERVICE FEE"),
                new ImportRuleEngine().suggester(List.of(fees)), AutoAcceptPolicy.atLeast("0.95"), AutoAddScope.DEFAULT, NO_RATES);

        assertThat(fee.waitsForReview()).isTrue();
        assertThat(fee.transaction().status()).isEqualTo(BankTransaction.Status.FOR_REVIEW);
    }

    // ---- helpers

    private ImportRule rule(String name, String contains, RuleAction action, boolean autoAdd) {
        return ImportRule.create(chart, new ImportRule.Definition(name, Set.of(), ImportRule.Direction.BOTH,
                ImportRule.MatchMode.ALL, List.of(new DescriptionContains(contains)), action, autoAdd), 10);
    }

    private BankTransaction bdoLine(String amount, String description) {
        return BankTransaction.imported(bdo, PHP, NOV_3, new BigDecimal(amount), description, null, "k:" + description + amount);
    }

    private BankTransaction dollarLine(String amount, String description) {
        return BankTransaction.imported(dollars, USD, NOV_3, new BigDecimal(amount), description, null, "u:" + description);
    }

    private JournalEntry save(BankReviewService.Reviewed reviewed) {
        JournalEntry entry = reviewed.entry().orElseThrow();
        books.add(entry);
        return entry;
    }

    private Ledger ledger() {
        return new Ledger(chart, books);
    }

    private Account account(AccountId id) {
        return chart.find(id).orElseThrow();
    }

    private static JournalLine lineOn(JournalEntry entry, AccountId accountId) {
        return entry.lines().stream().filter(l -> l.accountId().equals(accountId)).findFirst().orElseThrow();
    }
}
