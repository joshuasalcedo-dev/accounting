package io.joshuasalcedo.accounting.domain.bank.rule;

import io.joshuasalcedo.accounting.domain.bank.service.ImportRuleEngine;
import io.joshuasalcedo.accounting.domain.Aggregate;
import io.joshuasalcedo.accounting.domain.DomainClock;
import io.joshuasalcedo.accounting.domain.Side;
import io.joshuasalcedo.accounting.domain.bank.entity.BankAccountId;
import io.joshuasalcedo.accounting.domain.bank.entity.BankTransaction;
import io.joshuasalcedo.accounting.domain.core.account.Account;
import io.joshuasalcedo.accounting.domain.core.account.ChartOfAccounts;
import io.joshuasalcedo.accounting.domain.core.account.ChartOfAccountsId;

import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * A rule for reviewing imported bank transactions, e.g. "bank side CREDIT (money out), description
 * contains GRAB: book to Travel". The rule names the exact account(s) it books to; the bank side
 * decides which way: when the bank is debited (money in) they are credited, when the bank is
 * credited (money out) they are debited. It only ever suggests; see {@code ImportRuleEngine}. A
 * rule marked {@code autoAdd} lets its suggestions be accepted without a person looking.
 *
 * <p>Rules belong to one set of books. When several match, the one with the lowest priority
 * number wins.
 */
public final class ImportRule extends Aggregate<ImportRuleId, ImportRuleEvent> {

    /**
     * The side the transaction must post to the bank's own account for the rule to apply:
     * {@code DEBIT} is money in (the bank balance goes up), {@code CREDIT} is money out.
     */
    public enum Direction {
        DEBIT, CREDIT, BOTH;

        boolean allows(BankTransaction t) {
            return this == BOTH || (this == DEBIT ? t.side() == Side.DEBIT : t.side() == Side.CREDIT);
        }
    }

    /** Whether every condition must match, or any one. */
    public enum MatchMode { ALL, ANY }

    /**
     * Everything about a rule a person sets.
     *
     * @param bankAccounts the bank accounts it applies to; empty for all of them
     * @param autoAdd      whether its suggestions are accepted without review
     */
    public record Definition(String name, Set<BankAccountId> bankAccounts, Direction direction, MatchMode matchMode,
                             List<RuleCondition> conditions, RuleAction action, boolean autoAdd) {
        public Definition {
            Objects.requireNonNull(name, "name");
            name = name.strip();
            if (name.isEmpty()) {
                throw new IllegalArgumentException("A rule needs a name");
            }
            bankAccounts = Set.copyOf(Objects.requireNonNull(bankAccounts, "bankAccounts"));
            Objects.requireNonNull(direction, "direction");
            Objects.requireNonNull(matchMode, "matchMode");
            conditions = List.copyOf(Objects.requireNonNull(conditions, "conditions"));
            Objects.requireNonNull(action, "action");
            if (conditions.isEmpty()) {
                throw new IllegalArgumentException("A rule needs at least one condition");
            }
        }
    }

    private final ChartOfAccountsId chartId;
    private Definition definition;
    private int priority;
    private boolean enabled = true;

    private ImportRule(ImportRuleId id, ChartOfAccountsId chartId, Definition definition, int priority) {
        super(id);
        this.chartId = Objects.requireNonNull(chartId, "chartId");
        this.definition = Objects.requireNonNull(definition, "definition");
        this.priority = priority;
    }

    /**
     * A new, enabled rule in {@code chart}'s books. Records {@code ImportRuleCreated}.
     *
     * @param priority lower runs first when several rules match
     * @throws IllegalArgumentException if the rule books to an account not in the chart, or inactive
     */
    public static ImportRule create(ChartOfAccounts chart, Definition definition, int priority) {
        Objects.requireNonNull(chart, "chart");
        requireBookable(chart, definition);
        ImportRule rule = new ImportRule(ImportRuleId.newId(), chart.id(), definition, priority);
        rule.recordEvent(new ImportRuleEvent.ImportRuleCreated(rule.id(), rule.chartId, rule.snapshot(), DomainClock.now()));
        return rule;
    }

    // ---- changes

    /** Replaces what the rule does and when. Records {@code ImportRuleUpdated} if anything changed. */
    public void update(ChartOfAccounts chart, Definition newDefinition) {
        requireSameBooks(chart);
        requireBookable(chart, newDefinition);
        if (newDefinition.equals(definition)) return;
        definition = newDefinition;
        recordUpdated();
    }

    public void changePriority(int newPriority) {
        if (newPriority == priority) return;
        priority = newPriority;
        recordUpdated();
    }

    public void enable() {
        if (enabled) return;
        enabled = true;
        recordUpdated();
    }

    /** Stops the rule from suggesting anything, without losing it. */
    public void disable() {
        if (!enabled) return;
        enabled = false;
        recordUpdated();
    }

    /**
     * Marks the rule as deleted: records {@code ImportRuleDeleted}. The caller then removes it from
     * storage and publishes the event.
     */
    public void delete() {
        recordEvent(new ImportRuleEvent.ImportRuleDeleted(id(), chartId, snapshot(), DomainClock.now()));
    }

    private void recordUpdated() {
        recordEvent(new ImportRuleEvent.ImportRuleUpdated(id(), chartId, snapshot(), DomainClock.now()));
    }

    // ---- matching

    /**
     * Whether the rule applies to {@code transaction}: it is enabled, the transaction is in the same
     * books and one of its bank accounts, the money moves the right way, and the conditions match.
     */
    public boolean matches(BankTransaction transaction) {
        Objects.requireNonNull(transaction, "transaction");
        if (!enabled || !transaction.chartId().equals(chartId)) return false;
        if (!definition.bankAccounts().isEmpty() && !definition.bankAccounts().contains(transaction.bankAccountId())) {
            return false;
        }
        if (!definition.direction().allows(transaction)) return false;
        return definition.matchMode() == MatchMode.ALL
                ? definition.conditions().stream().allMatch(c -> c.matches(transaction))
                : definition.conditions().stream().anyMatch(c -> c.matches(transaction));
    }

    // ---- queries

    public ChartOfAccountsId chartId() { return chartId; }
    public Definition definition() { return definition; }
    public String name() { return definition.name(); }
    public int priority() { return priority; }
    public boolean isEnabled() { return enabled; }

    // ---- checks

    private void requireSameBooks(ChartOfAccounts chart) {
        Objects.requireNonNull(chart, "chart");
        if (!chart.id().equals(chartId)) {
            throw new IllegalArgumentException("Rule " + name() + " belongs to another set of books");
        }
    }

    private static void requireBookable(ChartOfAccounts chart, Definition definition) {
        Objects.requireNonNull(definition, "definition");
        if (definition.action() instanceof RuleAction.Categorize categorize) {
            for (var accountId : categorize.template().accounts()) {
                Account account = chart.find(accountId).orElseThrow(() -> new IllegalArgumentException(
                        "Rule " + definition.name() + " books to account " + accountId + ", which is not in the chart"));
                if (!account.isActive()) {
                    throw new IllegalArgumentException("Rule " + definition.name() + " books to account "
                            + account + ", which is inactive");
                }
            }
        }
    }

    // ---- storage

    public record Snapshot(ImportRuleId id, ChartOfAccountsId chartId, Definition definition, int priority,
                           boolean enabled, long version) {
    }

    public Snapshot snapshot() {
        return new Snapshot(id(), chartId, definition, priority, enabled, version());
    }

    /** Rebuilds a stored rule, without events. */
    public static ImportRule restore(Snapshot s) {
        Objects.requireNonNull(s, "snapshot");
        ImportRule rule = new ImportRule(s.id(), s.chartId(), s.definition(), s.priority());
        rule.enabled = s.enabled();
        rule.restoreVersion(s.version());
        return rule;
    }

    @Override
    public String toString() {
        return name();
    }
}
