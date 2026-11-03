package io.joshuasalcedo.accounting.domain.bank.reconciliation;

import io.joshuasalcedo.accounting.domain.Side;
import io.joshuasalcedo.accounting.domain.bank.entity.BankAccount;
import io.joshuasalcedo.accounting.domain.bank.entity.BankTransaction;
import io.joshuasalcedo.accounting.domain.core.account.ChartOfAccounts;
import io.joshuasalcedo.accounting.domain.core.journal.ForeignAmount;
import io.joshuasalcedo.accounting.domain.core.journal.JournalEntryId;
import io.joshuasalcedo.accounting.domain.core.ledger.Ledger;
import io.joshuasalcedo.accounting.domain.core.ledger.LedgerPosting;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Reconciles a bank account's statements against the books.
 *
 * <p>The flow: {@link #start} with the statement's date and ending balance; show the
 * {@link #candidates}; {@link #autoClear} the ones that came from reviewed bank transactions; let a
 * person tick off the rest with {@link Reconciliation#clear}; then {@link #complete} when the
 * difference is zero.
 *
 * <p>It works only on what it is given and loads or saves nothing. The caller saves the
 * reconciliation and publishes its recorded events.
 */
public final class ReconciliationService {

    /**
     * Starts reconciling a statement.
     *
     * @param latest the bank account's latest reconciliation, e.g. from
     *               {@code reconciliationRepository.findLatest}; empty if it has none
     * @see Reconciliation#start
     */
    public Reconciliation start(ChartOfAccounts chart, BankAccount bankAccount, Optional<Reconciliation> latest,
                                java.time.LocalDate statementDate, BigDecimal endingBalance) {
        requireSameBooks(chart, bankAccount);
        return Reconciliation.start(bankAccount, latest, statementDate, endingBalance);
    }

    /**
     * What can be ticked off: every entry on the bank's ledger account dated on or before the
     * statement, not already cleared by an earlier reconciliation of this bank account. Each entry
     * shows once, with its net effect on the account in the account's own currency; an entry that
     * nets to zero there is left out. Items already ticked in {@code reconciliation} are included.
     *
     * @param reconciled finds the completed reconciliations that cleared an entry
     */
    public List<ReconciliationItem> candidates(Ledger ledger, BankAccount bankAccount, Reconciliation reconciliation,
                                               ReconciledEntries reconciled) {
        Objects.requireNonNull(ledger, "ledger");
        requireSameBooks(ledger.chart(), bankAccount);
        requireSameAccount(bankAccount, reconciliation);
        Objects.requireNonNull(reconciled, "reconciled");

        Map<JournalEntryId, List<LedgerPosting>> byEntry = new LinkedHashMap<>();
        for (LedgerPosting posting : ledger.postings(bankAccount.accountId())) {
            if (!posting.date().isAfter(reconciliation.statementDate())) {
                byEntry.computeIfAbsent(posting.entryId(), id -> new ArrayList<>()).add(posting);
            }
        }
        List<ReconciliationItem> items = new ArrayList<>();
        byEntry.forEach((entryId, postings) -> {
            BigDecimal net = postings.stream().map(ReconciliationService::signedAccountAmount)
                    .reduce(BigDecimal.ZERO, BigDecimal::add);
            if (net.signum() == 0) {
                return;
            }
            boolean clearedEarlier = reconciled.find(entryId, bankAccount.id())
                    .filter(other -> !other.equals(reconciliation))
                    .isPresent();
            if (!clearedEarlier) {
                LedgerPosting first = postings.getFirst();
                items.add(new ReconciliationItem(entryId, first.date(), first.description(), net));
            }
        });
        return List.copyOf(items);
    }

    /**
     * Ticks off the candidates that came from bank transactions already added or matched, since
     * those were on a bank statement. Only transactions of this bank account dated on or before the
     * statement count.
     *
     * @param reviewed the bank account's reviewed transactions, e.g. from
     *                 {@code bankTransactionRepository.findByBankAccount}
     * @return the items it ticked off
     */
    public List<ReconciliationItem> autoClear(Reconciliation reconciliation, List<ReconciliationItem> candidates,
                                              List<BankTransaction> reviewed) {
        Objects.requireNonNull(reconciliation, "reconciliation");
        Objects.requireNonNull(candidates, "candidates");
        Objects.requireNonNull(reviewed, "reviewed");
        Set<JournalEntryId> onStatement = reviewed.stream()
                .filter(t -> t.bankAccountId().equals(reconciliation.bankAccountId()))
                .filter(t -> t.status() == BankTransaction.Status.ADDED || t.status() == BankTransaction.Status.MATCHED)
                .filter(t -> !t.date().isAfter(reconciliation.statementDate()))
                .flatMap(t -> t.entryId().stream())
                .collect(Collectors.toSet());
        List<ReconciliationItem> ticked = new ArrayList<>();
        for (ReconciliationItem item : candidates) {
            if (onStatement.contains(item.entryId()) && !reconciliation.isCleared(item.entryId())) {
                reconciliation.clear(item);
                ticked.add(item);
            }
        }
        return List.copyOf(ticked);
    }

    /**
     * Completes the reconciliation after checking each ticked item against the ledger as it is now,
     * in case an entry was voided or cleared elsewhere since it was ticked.
     *
     * @throws IllegalStateException if a ticked item no longer matches the ledger, or the difference is not zero
     */
    public void complete(Reconciliation reconciliation, Ledger ledger, BankAccount bankAccount,
                         ReconciledEntries reconciled) {
        Map<JournalEntryId, ReconciliationItem> current = candidates(ledger, bankAccount, reconciliation, reconciled)
                .stream().collect(Collectors.toMap(ReconciliationItem::entryId, item -> item));
        List<String> changed = new ArrayList<>();
        for (ReconciliationItem item : reconciliation.clearedItems()) {
            ReconciliationItem now = current.get(item.entryId());
            if (now == null || now.amount().compareTo(item.amount()) != 0) {
                changed.add(item.description() + " (" + item.date() + ")");
            }
        }
        if (!changed.isEmpty()) {
            throw new IllegalStateException("These cleared items changed in the books since they were ticked; "
                    + "untick them and check again: " + String.join(", ", changed));
        }
        reconciliation.complete();
    }

    /**
     * Undoes a completed reconciliation. Only the latest one may be undone, so the chain of
     * beginning balances stays right.
     *
     * @param latest the bank account's latest reconciliation
     */
    public void undo(Reconciliation reconciliation, Optional<Reconciliation> latest, String reason) {
        Objects.requireNonNull(reconciliation, "reconciliation");
        Objects.requireNonNull(latest, "latest");
        if (latest.filter(reconciliation::equals).isEmpty()) {
            throw new IllegalStateException("Only the latest reconciliation can be undone; undo "
                    + latest.map(Reconciliation::toString).orElse("the later ones") + " first");
        }
        reconciliation.undo(reason);
    }

    // ---- helpers

    /** Positive for money in, in the bank account's own currency. */
    private static BigDecimal signedAccountAmount(LedgerPosting posting) {
        BigDecimal amount = posting.foreignAmount().map(ForeignAmount::amount).orElse(posting.amount());
        return posting.side() == Side.DEBIT ? amount : amount.negate();
    }

    private static void requireSameBooks(ChartOfAccounts chart, BankAccount bankAccount) {
        Objects.requireNonNull(chart, "chart");
        Objects.requireNonNull(bankAccount, "bankAccount");
        if (!bankAccount.chartId().equals(chart.id())) {
            throw new IllegalArgumentException("The bank account belongs to another set of books");
        }
    }

    private static void requireSameAccount(BankAccount bankAccount, Reconciliation reconciliation) {
        Objects.requireNonNull(reconciliation, "reconciliation");
        if (!reconciliation.bankAccountId().equals(bankAccount.id())) {
            throw new IllegalArgumentException("The reconciliation belongs to another bank account");
        }
    }
}
