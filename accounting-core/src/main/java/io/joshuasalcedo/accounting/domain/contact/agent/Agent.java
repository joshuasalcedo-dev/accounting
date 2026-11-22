package io.joshuasalcedo.accounting.domain.contact.agent;

import io.joshuasalcedo.accounting.domain.core.account.AccountId;
import io.joshuasalcedo.accounting.domain.core.account.ChartOfAccountsId;
import io.joshuasalcedo.accounting.domain.income.commission.CommissionEarned;
import io.joshuasalcedo.accounting.domain.income.commission.CommissionPayout;
import io.joshuasalcedo.accounting.domain.income.commission.CommissionPlan;
import io.joshuasalcedo.accounting.domain.income.invoice.InvoiceEvent;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * A sales agent: someone who sells for the business and earns a commission on what they sell, by their
 * {@link CommissionPlan}. A contact: who they are and their plan, and what happened with them, kept as it happens:
 * each commission earned (or taken back) on their sales, and each payout. What the business owes them follows.
 * Their sales' invoices raise the events; an agent keeps track, and says what each one earned them ({@link #on}).
 */
public final class Agent {

    private final AgentId id;
    private final ChartOfAccountsId chartId;
    private String name;
    private CommissionPlan plan;
    private final Map<String, CommissionEarned> commissions = new LinkedHashMap<>();
    private final List<CommissionPayout> payouts = new ArrayList<>();
    private long version;

    private Agent(AgentId id, ChartOfAccountsId chartId, String name, CommissionPlan plan) {
        this.id = Objects.requireNonNull(id, "id");
        this.chartId = Objects.requireNonNull(chartId, "chartId");
        this.name = requireName(name);
        this.plan = requirePlan(id, plan);
    }

    /** A new agent in the books, on {@code plan} (made for their id: {@link #newId}). */
    public static Agent create(AgentId id, ChartOfAccountsId chartId, String name, CommissionPlan plan) {
        return new Agent(id, chartId, name, plan);
    }

    /** An id for a new agent, to make their plan with before creating them. */
    public static AgentId newId() {
        return AgentId.newId();
    }

    public void rename(String newName) {
        this.name = requireName(newName);
    }

    /** A new plan, for sales from now on; what was earned stays earned. */
    public void changePlan(CommissionPlan plan) {
        this.plan = requirePlan(id, plan);
    }

    // ---------- what happened with them ----------

    /**
     * What one of their sales' invoice events earned them, if anything: by their plan when it is posted or paid, and
     * taken back when an invoice they earned on at posting is voided. Each is kept once: the same event again earns
     * nothing more. Another agent's sale earns nothing.
     */
    public Optional<CommissionEarned> on(InvoiceEvent event) {
        Objects.requireNonNull(event, "event");
        if (!id.equals(event.agent())) {
            return Optional.empty();
        }
        Optional<CommissionEarned> earned = event instanceof InvoiceEvent.InvoiceVoided v ? clawback(v) : plan.earned(event);
        return earned.filter(c -> commissions.putIfAbsent(c.key(), c) == null);
    }

    private Optional<CommissionEarned> clawback(InvoiceEvent.InvoiceVoided voided) {
        if (!voided.wasPosted()) {
            return Optional.empty();
        }
        List<CommissionEarned> onIt = commissions.values().stream().filter(c -> c.invoice().equals(voided.id())).toList();
        BigDecimal kept = onIt.stream().map(CommissionEarned::signedAmount).reduce(BigDecimal.ZERO, BigDecimal::add);
        if (kept.signum() <= 0) {
            return Optional.empty();
        }
        CommissionEarned first = onIt.getFirst();
        return Optional.of(new CommissionEarned("commission-" + id.value() + "-invoice-" + voided.id().value() + "-clawback",
                                                chartId, id, voided.id(), voided.number(), voided.date(), kept, true,
                                                first.expenseAccount(), first.payableAccount()));
    }

    /** Pays them part or all of what they are owed. Refused for more than that. */
    public CommissionPayout pay(LocalDate date, BigDecimal amount, AccountId paidFrom) {
        Objects.requireNonNull(amount, "amount");
        if (amount.compareTo(owed()) > 0) {
            throw new IllegalArgumentException(name + " is owed " + owed() + ", not " + amount);
        }
        CommissionPayout payout = new CommissionPayout(chartId, id, payouts.size() + 1, date, amount, paidFrom, plan.payableAccount());
        payouts.add(payout);
        return payout;
    }

    // ---------- what follows ----------

    /** What they earned in all, less what was taken back. */
    public BigDecimal earned() {
        return commissions.values().stream().map(CommissionEarned::signedAmount).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    public BigDecimal paid() {
        return payouts.stream().map(CommissionPayout::amount).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    /** What the business owes them: earned, less paid. */
    public BigDecimal owed() {
        return earned().subtract(paid());
    }

    public List<CommissionEarned> commissions() { return List.copyOf(commissions.values()); }
    public List<CommissionPayout> payouts() { return List.copyOf(payouts); }
    public AgentId id() { return id; }
    public ChartOfAccountsId chartId() { return chartId; }
    public String name() { return name; }
    public CommissionPlan plan() { return plan; }
    public long version() { return version; }

    public record Snapshot(AgentId id, ChartOfAccountsId chartId, String name, CommissionPlan plan,
                           List<CommissionEarned> commissions, List<CommissionPayout> payouts, long version) {
    }

    public Snapshot snapshot() {
        return new Snapshot(id, chartId, name, plan, commissions(), payouts(), version);
    }

    public static Agent restore(Snapshot s) {
        Agent a = new Agent(s.id(), s.chartId(), s.name(), s.plan());
        s.commissions().forEach(c -> a.commissions.put(c.key(), c));
        a.payouts.addAll(s.payouts());
        a.version = s.version();
        return a;
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof Agent a && a.id.equals(id);
    }

    @Override
    public int hashCode() {
        return id.hashCode();
    }

    private static String requireName(String name) {
        Objects.requireNonNull(name, "name");
        if (name.isBlank()) {
            throw new IllegalArgumentException("An agent needs a name");
        }
        return name.strip();
    }

    private static CommissionPlan requirePlan(AgentId id, CommissionPlan plan) {
        Objects.requireNonNull(plan, "plan");
        if (!plan.agent().equals(id)) {
            throw new IllegalArgumentException("That plan is another agent's");
        }
        return plan;
    }
}
