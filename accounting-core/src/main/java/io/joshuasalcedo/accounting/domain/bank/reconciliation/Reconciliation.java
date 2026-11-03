package io.joshuasalcedo.accounting.domain.bank.reconciliation;

import io.joshuasalcedo.accounting.domain.bank.service.ReconciliationService;
import io.joshuasalcedo.accounting.domain.Aggregate;
import io.joshuasalcedo.accounting.domain.DomainClock;
import io.joshuasalcedo.accounting.domain.bank.entity.BankAccount;
import io.joshuasalcedo.accounting.domain.bank.entity.BankAccountId;
import io.joshuasalcedo.accounting.domain.core.account.ChartOfAccountsId;
import io.joshuasalcedo.accounting.domain.core.journal.JournalEntryId;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Checks one bank statement against the books. You give the statement's date and ending balance,
 * then tick off ("clear") each journal entry on the bank's ledger account that also shows on the
 * statement. When the beginning balance plus the cleared items equals the statement's ending
 * balance, the difference is zero and it can be completed. Completing locks the cleared entries:
 * they can no longer be voided, and the bank transactions behind them can no longer be reopened,
 * until the reconciliation is undone.
 *
 * <p>Reconciliations of one bank account form a chain. Each one starts from the ending balance of
 * the one before (zero for the first), and a new one can start only after the one before is
 * completed. Entries left unticked carry forward to the next statement.
 *
 * <p>Amounts are in the bank account's own currency, the one the statement is in. A positive
 * amount is money in.
 */
public final class Reconciliation extends Aggregate<ReconciliationId, ReconciliationEvent> {

    public enum Status {
        /** Items are being ticked off; nothing is locked yet. */
        IN_PROGRESS,
        /** The statement agreed with the books; the cleared entries are locked. */
        COMPLETED
    }

    private final ChartOfAccountsId chartId;
    private final BankAccountId bankAccountId;
    private final LocalDate previousStatementDate; // null for the first reconciliation
    private final BigDecimal beginningBalance;
    private LocalDate statementDate;
    private BigDecimal endingBalance;
    private Status status = Status.IN_PROGRESS;
    private final Map<JournalEntryId, ReconciliationItem> cleared = new LinkedHashMap<>();
    private Instant completedAt; // null unless completed

    private Reconciliation(ReconciliationId id, ChartOfAccountsId chartId, BankAccountId bankAccountId,
                           LocalDate previousStatementDate, BigDecimal beginningBalance,
                           LocalDate statementDate, BigDecimal endingBalance) {
        super(id);
        this.chartId = Objects.requireNonNull(chartId, "chartId");
        this.bankAccountId = Objects.requireNonNull(bankAccountId, "bankAccountId");
        this.previousStatementDate = previousStatementDate;
        this.beginningBalance = Objects.requireNonNull(beginningBalance, "beginningBalance");
        this.statementDate = requireAfterPrevious(statementDate);
        this.endingBalance = Objects.requireNonNull(endingBalance, "endingBalance");
    }

    /**
     * Starts reconciling the statement ending on {@code statementDate}. Records
     * {@code ReconciliationStarted}.
     *
     * @param previous      the bank account's latest reconciliation, or empty if it has none
     * @param endingBalance the ending balance printed on the statement
     * @throws IllegalStateException    if the previous one is not completed yet
     * @throws IllegalArgumentException if {@code previous} is another bank account's, or the
     *                                  statement does not end after the previous one
     */
    public static Reconciliation start(BankAccount bankAccount, Optional<Reconciliation> previous,
                                       LocalDate statementDate, BigDecimal endingBalance) {
        Objects.requireNonNull(bankAccount, "bankAccount");
        Objects.requireNonNull(previous, "previous");
        previous.ifPresent(p -> {
            if (!p.bankAccountId.equals(bankAccount.id())) {
                throw new IllegalArgumentException("The previous reconciliation belongs to another bank account");
            }
            if (p.status != Status.COMPLETED) {
                throw new IllegalStateException("The reconciliation of the statement ending " + p.statementDate
                        + " is not finished; complete it first");
            }
        });
        Reconciliation reconciliation = new Reconciliation(ReconciliationId.newId(), bankAccount.chartId(),
                bankAccount.id(), previous.map(p -> p.statementDate).orElse(null),
                previous.map(p -> p.endingBalance).orElse(BigDecimal.ZERO), statementDate, endingBalance);
        reconciliation.recordEvent(new ReconciliationEvent.ReconciliationStarted(reconciliation.id(),
                reconciliation.bankAccountId, reconciliation.snapshot(), DomainClock.now()));
        return reconciliation;
    }

    // ---- while in progress

    /**
     * Corrects the statement's date or ending balance.
     *
     * @throws IllegalArgumentException if a cleared item is dated after the new date
     */
    public void changeStatement(LocalDate statementDate, BigDecimal endingBalance) {
        requireInProgress();
        LocalDate checkedDate = requireAfterPrevious(statementDate);
        Objects.requireNonNull(endingBalance, "endingBalance");
        cleared.values().stream().filter(item -> item.date().isAfter(checkedDate)).findFirst().ifPresent(item -> {
            throw new IllegalArgumentException("Cleared entry " + item.description() + " is dated " + item.date()
                    + ", after " + checkedDate + "; untick it first");
        });
        this.statementDate = checkedDate;
        this.endingBalance = endingBalance;
    }

    /**
     * Ticks off an item that shows on the statement. Use the items from
     * {@code ReconciliationService.candidates}, which come from the ledger.
     *
     * @throws IllegalArgumentException if it is dated after the statement, or already ticked
     */
    public void clear(ReconciliationItem item) {
        requireInProgress();
        Objects.requireNonNull(item, "item");
        if (item.date().isAfter(statementDate)) {
            throw new IllegalArgumentException(item.description() + " is dated " + item.date()
                    + ", after the statement date " + statementDate);
        }
        if (cleared.containsKey(item.entryId())) {
            throw new IllegalArgumentException(item.description() + " is already cleared");
        }
        cleared.put(item.entryId(), item);
    }

    /** Unticks an item. Does nothing if it was not ticked. */
    public void unclear(JournalEntryId entryId) {
        requireInProgress();
        cleared.remove(Objects.requireNonNull(entryId, "entryId"));
    }

    /**
     * Completes it. Records {@code ReconciliationCompleted}. Prefer
     * {@code ReconciliationService.complete}, which first checks the cleared items against the ledger.
     *
     * @throws IllegalStateException if the difference is not zero
     */
    public void complete() {
        requireInProgress();
        if (!isBalanced()) {
            throw new IllegalStateException("The difference is " + difference().toPlainString()
                    + "; it must be zero to finish");
        }
        status = Status.COMPLETED;
        completedAt = DomainClock.now();
        recordEvent(new ReconciliationEvent.ReconciliationCompleted(id(), bankAccountId, statementDate,
                endingBalance, cleared.keySet(), completedAt));
    }

    /**
     * Opens a completed reconciliation again, unlocking its entries. Records
     * {@code ReconciliationUndone}. Only the latest one should be undone; see
     * {@code ReconciliationService.undo}.
     */
    public void undo(String reason) {
        if (status != Status.COMPLETED) {
            throw new IllegalStateException("Only a completed reconciliation can be undone");
        }
        Objects.requireNonNull(reason, "reason");
        if (reason.isBlank()) {
            throw new IllegalArgumentException("A reason is needed to undo a reconciliation");
        }
        status = Status.IN_PROGRESS;
        completedAt = null;
        recordEvent(new ReconciliationEvent.ReconciliationUndone(id(), bankAccountId, reason.strip(), DomainClock.now()));
    }

    // ---- queries

    public ChartOfAccountsId chartId() { return chartId; }
    public BankAccountId bankAccountId() { return bankAccountId; }
    /** The previous statement's date; empty for the first reconciliation. */
    public Optional<LocalDate> previousStatementDate() { return Optional.ofNullable(previousStatementDate); }
    public BigDecimal beginningBalance() { return beginningBalance; }
    public LocalDate statementDate() { return statementDate; }
    public BigDecimal endingBalance() { return endingBalance; }
    public Status status() { return status; }
    public boolean isCompleted() { return status == Status.COMPLETED; }
    public Optional<Instant> completedAt() { return Optional.ofNullable(completedAt); }

    public List<ReconciliationItem> clearedItems() {
        return List.copyOf(cleared.values());
    }

    public Set<JournalEntryId> clearedEntries() {
        return Set.copyOf(cleared.keySet());
    }

    public boolean isCleared(JournalEntryId entryId) {
        return cleared.containsKey(entryId);
    }

    /** Money in that was ticked off. */
    public BigDecimal clearedDeposits() {
        return cleared.values().stream().map(ReconciliationItem::amount).filter(a -> a.signum() > 0)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    /** Money out that was ticked off, as a negative amount. */
    public BigDecimal clearedPayments() {
        return cleared.values().stream().map(ReconciliationItem::amount).filter(a -> a.signum() < 0)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    /** The beginning balance plus every ticked item. */
    public BigDecimal clearedBalance() {
        return beginningBalance.add(clearedDeposits()).add(clearedPayments());
    }

    /** The statement's ending balance minus the cleared balance; zero when they agree. */
    public BigDecimal difference() {
        return endingBalance.subtract(clearedBalance());
    }

    public boolean isBalanced() {
        return difference().signum() == 0;
    }

    // ---- storage

    public record Snapshot(ReconciliationId id, ChartOfAccountsId chartId, BankAccountId bankAccountId,
                           LocalDate previousStatementDate, BigDecimal beginningBalance, LocalDate statementDate,
                           BigDecimal endingBalance, Status status, List<ReconciliationItem> cleared,
                           Instant completedAt, long version) {
        public Snapshot {
            cleared = List.copyOf(cleared);
        }
    }

    public Snapshot snapshot() {
        return new Snapshot(id(), chartId, bankAccountId, previousStatementDate, beginningBalance, statementDate,
                endingBalance, status, clearedItems(), completedAt, version());
    }

    /** Rebuilds a stored reconciliation. Records no events. */
    public static Reconciliation restore(Snapshot s) {
        Reconciliation r = new Reconciliation(s.id(), s.chartId(), s.bankAccountId(), s.previousStatementDate(),
                s.beginningBalance(), s.statementDate(), s.endingBalance());
        s.cleared().forEach(r::clear);
        r.status = Objects.requireNonNull(s.status(), "status");
        r.completedAt = s.completedAt();
        if (r.isCompleted() != (r.completedAt != null) || (r.isCompleted() && !r.isBalanced())) {
            throw new IllegalArgumentException("Stored reconciliation " + s.id().value() + " is inconsistent");
        }
        r.restoreVersion(s.version());
        return r;
    }

    @Override
    public String toString() {
        return "Reconciliation[" + bankAccountId.value() + " through " + statementDate + ", " + status + "]";
    }

    // ---- checks

    private void requireInProgress() {
        if (status != Status.IN_PROGRESS) {
            throw new IllegalStateException("This reconciliation is completed; undo it to change it");
        }
    }

    private LocalDate requireAfterPrevious(LocalDate date) {
        Objects.requireNonNull(date, "statementDate");
        if (previousStatementDate != null && !date.isAfter(previousStatementDate)) {
            throw new IllegalArgumentException("The statement must end after the previous one, " + previousStatementDate);
        }
        return date;
    }
}
