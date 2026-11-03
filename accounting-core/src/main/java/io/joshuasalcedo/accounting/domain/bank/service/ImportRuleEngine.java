package io.joshuasalcedo.accounting.domain.bank.service;

import io.joshuasalcedo.accounting.domain.bank.rule.EntryTemplate;
import io.joshuasalcedo.accounting.domain.bank.rule.ImportRule;
import io.joshuasalcedo.accounting.domain.bank.rule.ReviewSuggester;
import io.joshuasalcedo.accounting.domain.bank.rule.RuleAction;
import io.joshuasalcedo.accounting.domain.bank.rule.Suggestion;
import io.joshuasalcedo.accounting.domain.bank.entity.BankTransaction;

import java.math.BigDecimal;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Runs import rules against bank transactions waiting for review and turns the first matching
 * rule into a {@link Suggestion}. It never changes the transaction or the books.
 *
 * <p>Rules run by priority, lowest number first; ties go by name, so the order is always the same.
 * A matching rule's {@link EntryTemplate} is applied to the transaction to give the suggestion's lines.
 */
public final class ImportRuleEngine {

    /** Confidence of a rule's suggestion: rules are exact. */
    public static final BigDecimal RULE_CONFIDENCE = BigDecimal.ONE;

    /** The first matching rule's suggestion for {@code transaction}, or empty if none matches or it is already reviewed. */
    public Optional<Suggestion> suggest(BankTransaction transaction, List<ImportRule> rules) {
        Objects.requireNonNull(transaction, "transaction");
        Objects.requireNonNull(rules, "rules");
        if (transaction.status() != BankTransaction.Status.FOR_REVIEW) {
            return Optional.empty();
        }
        return matchingRules(transaction, rules).stream()
                .findFirst()
                .map(rule -> toSuggestion(transaction, rule));
    }

    /**
     * Every rule that matches {@code transaction}, in the order they run, the winner first. For
     * showing a person which rules apply, not just the one that won.
     */
    public List<ImportRule> matchingRules(BankTransaction transaction, List<ImportRule> rules) {
        Objects.requireNonNull(transaction, "transaction");
        Objects.requireNonNull(rules, "rules");
        return rules.stream()
                .sorted(Comparator.comparingInt(ImportRule::priority).thenComparing(ImportRule::name))
                .filter(rule -> rule.matches(transaction))
                .toList();
    }

    /** The rules as a {@link ReviewSuggester}, e.g. to combine with an AI suggester. */
    public ReviewSuggester suggester(List<ImportRule> rules) {
        List<ImportRule> fixed = List.copyOf(rules);
        return transaction -> suggest(transaction, fixed);
    }

    private static Suggestion toSuggestion(BankTransaction transaction, ImportRule rule) {
        boolean autoAccept = rule.definition().autoAdd();
        String sourceId = "rule:" + rule.id().value() + " (" + rule.name() + ")";
        return switch (rule.definition().action()) {
            case RuleAction.Categorize categorize -> Suggestion.add(transaction, categorize.template(),
                    Suggestion.Source.RULE, sourceId, RULE_CONFIDENCE, autoAccept);
            case RuleAction.Exclude exclude -> Suggestion.exclude(transaction, exclude.reason(),
                    Suggestion.Source.RULE, sourceId, RULE_CONFIDENCE, autoAccept);
        };
    }
}
