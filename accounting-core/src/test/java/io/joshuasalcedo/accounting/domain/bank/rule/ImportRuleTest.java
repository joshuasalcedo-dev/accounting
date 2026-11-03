package io.joshuasalcedo.accounting.domain.bank.rule;

import io.joshuasalcedo.accounting.domain.bank.service.ImportRuleEngine;
import io.joshuasalcedo.accounting.domain.Side;
import io.joshuasalcedo.accounting.domain.bank.entity.BankAccount;
import io.joshuasalcedo.accounting.domain.bank.entity.BankTransaction;
import io.joshuasalcedo.accounting.domain.bank.entity.BankAccountId;
import io.joshuasalcedo.accounting.domain.bank.rule.EntryTemplate.Share;
import io.joshuasalcedo.accounting.domain.bank.rule.ImportRule.Definition;
import io.joshuasalcedo.accounting.domain.bank.rule.ImportRule.Direction;
import io.joshuasalcedo.accounting.domain.bank.rule.ImportRule.MatchMode;
import io.joshuasalcedo.accounting.domain.bank.rule.RuleCondition.AmountBetween;
import io.joshuasalcedo.accounting.domain.bank.rule.RuleCondition.AmountEquals;
import io.joshuasalcedo.accounting.domain.bank.rule.RuleCondition.DescriptionContains;
import io.joshuasalcedo.accounting.domain.bank.rule.RuleCondition.DescriptionMatches;
import io.joshuasalcedo.accounting.domain.bank.rule.RuleCondition.DescriptionStartsWith;
import io.joshuasalcedo.accounting.domain.core.account.AccountCategory;
import io.joshuasalcedo.accounting.domain.core.account.AccountId;
import io.joshuasalcedo.accounting.domain.core.account.ChartOfAccounts;
import io.joshuasalcedo.accounting.domain.TestCharts;
import io.joshuasalcedo.accounting.domain.core.journal.JournalEntryId;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static io.joshuasalcedo.accounting.domain.core.money.FiatCurrency.PHP;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ImportRuleTest {

    private static final LocalDate DAY = LocalDate.of(2026, 11, 3);
    private static final AccountId BANK = new AccountId("10200");
    private static final AccountId RECEIVABLE = new AccountId("11000");
    private static final AccountId SALES = new AccountId("40000");
    private static final AccountId SERVICE_INCOME = new AccountId("40100");
    private static final AccountId BANK_CHARGES = new AccountId("60100");
    private static final AccountId SOFTWARE = new AccountId("61000");
    private static final AccountId TRAVEL = new AccountId("61400");

    private final ImportRuleEngine engine = new ImportRuleEngine();
    private ChartOfAccounts chart;
    private BankAccount bdo;

    @BeforeEach
    void setUp() {
        chart = TestCharts.general(PHP);
        bdo = BankAccount.create(chart.id(), BANK, "BDO", null, "Joshua Salcedo", "1234");
    }

    // ---- sides

    @Test
    void moneyInDebitsTheBankAndMoneyOutCreditsIt() {
        assertThat(transaction("25000", "SALARY CREDIT").side()).isEqualTo(Side.DEBIT);
        assertThat(transaction("25000", "SALARY CREDIT").counterSide()).isEqualTo(Side.CREDIT);
        assertThat(transaction("-1200", "GRAB*RIDE").side()).isEqualTo(Side.CREDIT);
        assertThat(transaction("-1200", "GRAB*RIDE").counterSide()).isEqualTo(Side.DEBIT);
    }

    @Test
    void moneyOutIsDebitedToTheRulesAccount() {
        ImportRule grab = rule("Grab rides", Direction.CREDIT, List.of(new DescriptionContains("grab")),
                RuleAction.Categorize.to(TRAVEL), 10, false);

        Suggestion suggestion = engine.suggest(transaction("-1200.00", "GRAB*RIDE MANILA"), List.of(grab)).orElseThrow();

        assertThat(suggestion.kind()).isEqualTo(Suggestion.Kind.ADD);
        assertThat(suggestion.lines()).singleElement().satisfies(line -> {
            assertThat(line.accountId()).isEqualTo(TRAVEL);
            assertThat(line.side()).isEqualTo(Side.DEBIT);
            assertThat(line.amount()).isEqualByComparingTo("1200.00");
        });
        assertThat(suggestion.source()).isEqualTo(Suggestion.Source.RULE);
        assertThat(suggestion.confidence()).isEqualByComparingTo("1");
    }

    @Test
    void moneyInIsCreditedToTheRulesAccount() {
        ImportRule clientPayments = rule("Client payments", Direction.DEBIT,
                List.of(new DescriptionStartsWith("payment from")), RuleAction.Categorize.to(RECEIVABLE), 10, false);

        Suggestion suggestion = engine.suggest(transaction("15000", "PAYMENT FROM ACME CORP"), List.of(clientPayments)).orElseThrow();

        assertThat(suggestion.lines()).singleElement().satisfies(line -> {
            assertThat(line.accountId()).isEqualTo(RECEIVABLE);
            assertThat(line.side()).isEqualTo(Side.CREDIT);
        });
    }

    @Test
    void aRuleForOneSideIgnoresTheOther() {
        ImportRule grabOut = rule("Grab rides", Direction.CREDIT, List.of(new DescriptionContains("grab")),
                RuleAction.Categorize.to(TRAVEL), 10, false);

        assertThat(engine.suggest(transaction("150", "GRAB REFUND"), List.of(grabOut))).isEmpty();
    }

    // ---- matching

    @Test
    void textMatchingIgnoresCaseAndRepeatedSpaces() {
        ImportRule rule = rule("Grab", Direction.BOTH, List.of(new DescriptionContains("  GRAB*ride   manila ")),
                RuleAction.Categorize.to(TRAVEL), 10, false);

        assertThat(rule.matches(transaction("-100", "grab*RIDE \n  Manila 2"))).isTrue();
    }

    @Test
    void allConditionsOrAnyCondition() {
        List<RuleCondition> conditions = List.of(new DescriptionContains("netflix"), new AmountEquals(new BigDecimal("549")));
        ImportRule all = rule("All", Direction.CREDIT, conditions, RuleAction.Categorize.to(SOFTWARE), 10, false);
        ImportRule any = ImportRule.create(chart, new Definition("Any", Set.of(), Direction.CREDIT, MatchMode.ANY,
                conditions, RuleAction.Categorize.to(SOFTWARE), false), 10);

        BankTransaction netflixOtherAmount = transaction("-649", "NETFLIX.COM");
        assertThat(all.matches(transaction("-549", "NETFLIX.COM"))).isTrue();
        assertThat(all.matches(netflixOtherAmount)).isFalse();
        assertThat(any.matches(netflixOtherAmount)).isTrue();
    }

    @Test
    void patternsAndAmountRanges() {
        ImportRule transfers = rule("GCash transfers", Direction.BOTH,
                List.of(new DescriptionMatches("transfer (to|from) 0917\\d{7}"), new AmountBetween(BigDecimal.ONE, new BigDecimal("5000"))),
                RuleAction.Categorize.to(SERVICE_INCOME), 10, false);

        assertThat(transfers.matches(transaction("3000", "Transfer from 09171234567"))).isTrue();
        assertThat(transfers.matches(transaction("6000", "Transfer from 09171234567"))).isFalse();
        assertThat(transfers.matches(transaction("3000", "Transfer from 0918"))).isFalse();
    }

    @Test
    void onlyAppliesToItsBankAccounts() {
        BankAccount gcash = BankAccount.create(chart.id(), new AccountId("10100"), "GCash", null, "J", "0917");
        ImportRule bdoOnly = ImportRule.create(chart, new Definition("BDO fees", Set.of(bdo.id()), Direction.CREDIT,
                MatchMode.ALL, List.of(new DescriptionContains("fee")), RuleAction.Categorize.to(BANK_CHARGES), false), 10);

        assertThat(bdoOnly.matches(transaction("-50", "SERVICE FEE"))).isTrue();
        assertThat(bdoOnly.matches(BankTransaction.imported(gcash, PHP, DAY, new BigDecimal("-50"), "SERVICE FEE", null, "k")))
                .isFalse();
    }

    @Test
    void lowestPriorityWinsAndDisabledRulesAreSkipped() {
        ImportRule general = rule("Any Grab", Direction.CREDIT, List.of(new DescriptionContains("grab")),
                RuleAction.Categorize.to(TRAVEL), 20, false);
        ImportRule food = rule("Grab food", Direction.CREDIT, List.of(new DescriptionContains("grabfood")),
                new RuleAction.Exclude("Personal meals"), 10, false);
        BankTransaction lunch = transaction("-350", "GRABFOOD MAKATI");

        assertThat(engine.suggest(lunch, List.of(general, food)).orElseThrow().kind()).isEqualTo(Suggestion.Kind.EXCLUDE);

        food.disable();
        assertThat(engine.suggest(lunch, List.of(general, food)).orElseThrow().lines().getFirst().accountId()).isEqualTo(TRAVEL);
    }

    @Test
    void reviewedTransactionsGetNoSuggestion() {
        ImportRule grab = rule("Grab", Direction.CREDIT, List.of(new DescriptionContains("grab")),
                RuleAction.Categorize.to(TRAVEL), 10, false);
        BankTransaction ride = transaction("-1200", "GRAB*RIDE");
        ride.markAdded(JournalEntryId.newId());

        assertThat(engine.suggest(ride, List.of(grab))).isEmpty();
    }

    @Test
    void showsEveryMatchingRuleNotJustTheWinner() {
        ImportRule general = rule("Any Grab", Direction.CREDIT, List.of(new DescriptionContains("grab")),
                RuleAction.Categorize.to(TRAVEL), 20, false);
        ImportRule food = rule("Grab food", Direction.CREDIT, List.of(new DescriptionContains("grabfood")),
                new RuleAction.Exclude("Personal meals"), 10, false);
        ImportRule netflix = rule("Netflix", Direction.CREDIT, List.of(new DescriptionContains("netflix")),
                RuleAction.Categorize.to(SOFTWARE), 5, false);

        assertThat(engine.matchingRules(transaction("-350", "GRABFOOD MAKATI"), List.of(general, food, netflix)))
                .containsExactly(food, general);
    }

    // ---- splits

    @Test
    void splitsAlwaysAddUpToTheTransaction() {
        ImportRule platformPayout = rule("Platform payout", Direction.DEBIT, List.of(new DescriptionContains("payout")),
                new RuleAction.Categorize(EntryTemplate.split("Platform payout", Share.of(SALES, "90"), Share.of(BANK_CHARGES, "10"))),
                10, false);
        ImportRule thirds = rule("Thirds", Direction.CREDIT, List.of(new DescriptionContains("shared")),
                new RuleAction.Categorize(EntryTemplate.split(null, Share.of(TRAVEL, "33.33"), Share.of(SOFTWARE, "33.33"),
                        Share.of(BANK_CHARGES, "33.34"))), 10, false);

        Suggestion payout = engine.suggest(transaction("1000.01", "PAYOUT"), List.of(platformPayout)).orElseThrow();
        Suggestion shared = engine.suggest(transaction("-100", "SHARED COST"), List.of(thirds)).orElseThrow();

        assertThat(payout.lines()).extracting(EntryTemplate.PlannedLine::amount).map(BigDecimal::toPlainString)
                .containsExactly("900.01", "100.00");
        assertThat(payout.total()).isEqualByComparingTo("1000.01");
        assertThat(payout.template().memoIfAny()).contains("Platform payout");
        assertThat(shared.lines()).extracting(EntryTemplate.PlannedLine::amount).map(BigDecimal::toPlainString)
                .containsExactly("33.33", "33.33", "33.34");
    }

    // ---- checks when creating a rule

    @Test
    void refusesBadRules() {
        assertThatThrownBy(() -> rule("Nowhere", Direction.CREDIT, List.of(new DescriptionContains("x")),
                RuleAction.Categorize.to(new AccountId("69999")), 10, false))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("not in the chart");

        chart.deactivate(TRAVEL);
        assertThatThrownBy(() -> rule("Inactive", Direction.CREDIT, List.of(new DescriptionContains("x")),
                RuleAction.Categorize.to(TRAVEL), 10, false))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("inactive");

        assertThatThrownBy(() -> EntryTemplate.split(null, Share.of(SALES, "60"), Share.of(BANK_CHARGES, "30")))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("100%");
        assertThatThrownBy(() -> EntryTemplate.split(null, Share.of(SALES, "50"), Share.of(SALES, "50")))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("twice");
        assertThatThrownBy(() -> new DescriptionContains("  ")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new DescriptionMatches("grab(")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new AmountBetween(BigDecimal.TEN, BigDecimal.ONE)).isInstanceOf(IllegalArgumentException.class);
    }

    // ---- lifecycle

    @Test
    void changesRecordEventsAndRestoreGivesTheSameRule() {
        ImportRule grab = rule("Grab", Direction.CREDIT, List.of(new DescriptionContains("grab")),
                RuleAction.Categorize.to(TRAVEL), 10, false);
        assertThat(grab.pullEvents()).singleElement().isInstanceOf(ImportRuleEvent.ImportRuleCreated.class);

        grab.changePriority(5);
        grab.disable();
        grab.disable(); // no change, no event
        grab.update(chart, new Definition("Grab rides", Set.of(), Direction.CREDIT, MatchMode.ALL,
                List.of(new DescriptionContains("grab")), RuleAction.Categorize.to(TRAVEL), true));

        assertThat(grab.pullEvents()).hasSize(3).allSatisfy(e -> assertThat(e).isInstanceOf(ImportRuleEvent.ImportRuleUpdated.class));
        ImportRule restored = ImportRule.restore(grab.snapshot());
        assertThat(restored.snapshot()).isEqualTo(grab.snapshot());
        assertThat(restored.pullEvents()).isEmpty();
    }

    // ---- auto-accept and combining suggesters

    @Test
    void onlyAutoAddRulesAreAcceptedWithoutReview() {
        ImportRule trusted = rule("Bank fees", Direction.CREDIT, List.of(new DescriptionContains("fee")),
                RuleAction.Categorize.to(BANK_CHARGES), 10, true);
        ImportRule untrusted = rule("Grab", Direction.CREDIT, List.of(new DescriptionContains("grab")),
                RuleAction.Categorize.to(TRAVEL), 10, false);
        Suggestion fee = engine.suggest(transaction("-50", "SERVICE FEE"), List.of(trusted)).orElseThrow();
        Suggestion ride = engine.suggest(transaction("-50", "GRAB"), List.of(untrusted)).orElseThrow();

        assertThat(AutoAcceptPolicy.atLeast("0.95").accepts(fee)).isTrue();
        assertThat(AutoAcceptPolicy.atLeast("0.95").accepts(ride)).isFalse();
        assertThat(AutoAcceptPolicy.NEVER.accepts(fee)).isFalse();
    }

    @Test
    void rulesFirstThenAnotherSuggesterSuchAsAnAi() {
        ImportRule grab = rule("Grab", Direction.CREDIT, List.of(new DescriptionContains("grab")),
                RuleAction.Categorize.to(TRAVEL), 10, false);
        ReviewSuggester ai = t -> Optional.of(Suggestion.add(t, EntryTemplate.to(SOFTWARE),
                Suggestion.Source.AI, "test-model", new BigDecimal("0.80"), true));
        ReviewSuggester both = ReviewSuggester.firstOf(engine.suggester(List.of(grab)), ai);

        assertThat(both.suggest(transaction("-100", "GRAB")).orElseThrow().source()).isEqualTo(Suggestion.Source.RULE);
        Suggestion fromAi = both.suggest(transaction("-499", "CANVA PRO")).orElseThrow();
        assertThat(fromAi.source()).isEqualTo(Suggestion.Source.AI);
        assertThat(AutoAcceptPolicy.atLeast("0.95").accepts(fromAi)).isFalse(); // 0.80 is not sure enough
    }

    // ---- accounts for the other side

    @Test
    void likelyAccountsForMoneyOutStartWithExpenses() {
        var forRide = CounterAccounts.forTransaction(chart, bdo, transaction("-1200", "GRAB"));
        var forSalary = CounterAccounts.forTransaction(chart, bdo, transaction("25000", "SALARY"));

        assertThat(forRide.getFirst().category()).isEqualTo(AccountCategory.EXPENSE);
        assertThat(forSalary.getFirst().category()).isEqualTo(AccountCategory.REVENUE);
        assertThat(forRide).extracting(a -> a.id()).doesNotContain(BANK);
        assertThat(forRide).hasSize(chart.accounts().size() - 1);
    }

    // ---- helpers

    private ImportRule rule(String name, Direction direction, List<RuleCondition> conditions, RuleAction action,
                            int priority, boolean autoAdd) {
        return ImportRule.create(chart, new Definition(name, Set.<BankAccountId>of(), direction, MatchMode.ALL,
                conditions, action, autoAdd), priority);
    }

    private BankTransaction transaction(String amount, String description) {
        return BankTransaction.imported(bdo, PHP, DAY, new BigDecimal(amount), description, null, "key:" + description);
    }
}
