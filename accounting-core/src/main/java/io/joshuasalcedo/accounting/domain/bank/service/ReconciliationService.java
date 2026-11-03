package io.joshuasalcedo.accounting.domain.bank.service;

import io.joshuasalcedo.accounting.domain.bank.reconciliation.Reconciliation;
import io.joshuasalcedo.accounting.domain.bank.reconciliation.ReconciliationItem;
import io.joshuasalcedo.accounting.domain.Side;
import io.joshuasalcedo.accounting.domain.bank.entity.BankAccount;
import io.joshuasalcedo.accounting.domain.bank.entity.BankTransaction;
import io.joshuasalcedo.accounting.domain.bank.statement.BankStatement;
import io.joshuasalcedo.accounting.domain.bank.statement.StatementLine;
import io.joshuasalcedo.accounting.domain.core.account.Account;
import io.joshuasalcedo.accounting.domain.core.account.AccountId;
import io.joshuasalcedo.accounting.domain.core.account.ChartOfAccounts;
import io.joshuasalcedo.accounting.domain.core.journal.ForeignAmount;
import io.joshuasalcedo.accounting.domain.core.journal.JournalEntry;
import io.joshuasalcedo.accounting.domain.core.journal.JournalEntryId;
import io.joshuasalcedo.accounting.domain.core.ledger.Ledger;
import io.joshuasalcedo.accounting.domain.core.ledger.LedgerPosting;
import io.joshuasalcedo.accounting.domain.core.money.ExchangeRate;
import io.joshuasalcedo.accounting.domain.core.money.ExchangeRates;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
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
 * <p>The flow: {@link #start} with the statement's date and ending balance (or
 * {@link #startFromStatement} with an imported statement); show the {@link #candidates};
 * {@link #autoClear} the ones that came from reviewed bank transactions; let a person tick off the
 * rest with {@link Reconciliation#clear}; then {@link #complete} when the difference is zero, or
 * {@link #completeWithAdjustment} to book a small leftover difference.
 *
 * <p>It works only on what it is given and loads or saves nothing. The caller saves the
 * reconciliation and any entry it posted, then publishes their recorded events.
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
                                LocalDate statementDate, BigDecimal endingBalance) {
        Account ledgerAccount = requireSameBooks(chart, bankAccount);
        Objects.requireNonNull(endingBalance, "endingBalance");
        return Reconciliation.start(bankAccount, latest, statementDate, asCounted(ledgerAccount, endingBalance));
    }

    /**
     * A statement balance as the library counts it: money in is positive. A card or loan
     * statement shows what you owe as positive, so for those accounts it is turned around; a
     * reconciliation of a card then holds what you owe as a negative balance.
     */
    private static BigDecimal asCounted(Account ledgerAccount, BigDecimal statementBalance) {
        return ledgerAccount.normalSide() == Side.CREDIT ? statementBalance.negate() : statementBalance;
    }

    /**
     * Starts reconciling an imported statement, taking its date and ending balance from the
     * statement: its period end and closing balance, or else the date and running balance of its
     * newest line. If the statement gives an opening balance, it must equal the ending balance of
     * the last reconciliation; when it does not, a statement is missing or a reconciled entry was
     * changed.
     *
     * @throws IllegalArgumentException if the statement has no ending date or balance to take, or
     *                                  is in another currency than the bank account
     * @throws IllegalStateException    if its opening balance does not follow on from the last reconciliation
     */
    public Reconciliation startFromStatement(ChartOfAccounts chart, BankAccount bankAccount,
                                             Optional<Reconciliation> latest, BankStatement statement) {
        Account ledgerAccount = requireSameBooks(chart, bankAccount);
        Objects.requireNonNull(statement, "statement");
        Objects.requireNonNull(latest, "latest");
        if (statement.currency() != null && !statement.currency().equals(ledgerAccount.currency())) {
            throw new IllegalArgumentException("The statement is in " + statement.currency().code() + " but "
                    + bankAccount + " is in " + ledgerAccount.currency().code());
        }
        Optional<StatementLine> newest = newestLine(statement.lines());
        LocalDate date = Optional.ofNullable(statement.to())
                .or(() -> statement.lines().stream().map(StatementLine::date).max(LocalDate::compareTo))
                .orElseThrow(() -> new IllegalArgumentException("The statement has no end date and no lines"));
        BigDecimal ending = asCounted(ledgerAccount, statement.closing()
                .or(() -> newest.flatMap(StatementLine::balanceAfter))
                .orElseThrow(() -> new IllegalArgumentException(
                        "The statement has no closing balance; enter the ending balance with start")));
        latest.filter(Reconciliation::isCompleted).ifPresent(previous -> statement.opening().ifPresent(shown -> {
            BigDecimal opening = asCounted(ledgerAccount, shown);
            if (opening.compareTo(previous.endingBalance()) != 0) {
                throw new IllegalStateException("The statement opens at " + opening.toPlainString()
                        + " but the last reconciliation (statement ending " + previous.statementDate() + ") ended at "
                        + previous.endingBalance().toPlainString() + "; a statement may be missing, or a reconciled entry changed");
            }
        }));
        return Reconciliation.start(bankAccount, latest, date, ending);
    }

    /**
     * What can be ticked off: every entry on the bank's ledger account dated on or before the
     * statement, not already cleared by an earlier reconciliation of this bank account. Each entry
     * shows once, with its net effect on the account in the account's own currency; an entry that
     * nets to zero there is left out. A voided entry and its reversal cancel out, so both are left
     * out, as if neither happened. Items already ticked in {@code reconciliation} are included.
     *
     * @param reconciled the entries this bank account's completed reconciliations cleared, e.g.
     *                   {@code reconciliationRepository.findReconciledEntries(bankAccountId)}
     */
    public List<ReconciliationItem> candidates(Ledger ledger, BankAccount bankAccount, Reconciliation reconciliation,
                                               Set<JournalEntryId> reconciled) {
        Objects.requireNonNull(ledger, "ledger");
        requireSameBooks(ledger.chart(), bankAccount);
        requireSameAccount(bankAccount, reconciliation);
        Objects.requireNonNull(reconciled, "reconciled");

        List<LedgerPosting> all = ledger.postings(bankAccount.accountId());
        Set<JournalEntryId> onAccount = all.stream().map(LedgerPosting::entryId).collect(Collectors.toSet());
        Set<JournalEntryId> cancelledOut = new HashSet<>();
        for (LedgerPosting posting : all) {
            posting.reversal().filter(onAccount::contains).ifPresent(original -> {
                boolean eitherReconciled = clearedEarlier(reconciled, original, reconciliation)
                        || clearedEarlier(reconciled, posting.entryId(), reconciliation);
                if (!eitherReconciled) {
                    cancelledOut.add(original);
                    cancelledOut.add(posting.entryId());
                }
            });
        }

        Map<JournalEntryId, List<LedgerPosting>> byEntry = new LinkedHashMap<>();
        for (LedgerPosting posting : all) {
            if (!posting.date().isAfter(reconciliation.statementDate()) && !cancelledOut.contains(posting.entryId())) {
                byEntry.computeIfAbsent(posting.entryId(), id -> new ArrayList<>()).add(posting);
            }
        }
        List<ReconciliationItem> items = new ArrayList<>();
        byEntry.forEach((entryId, postings) -> {
            BigDecimal net = postings.stream().map(ReconciliationService::signedAccountAmount)
                    .reduce(BigDecimal.ZERO, BigDecimal::add);
            if (net.signum() != 0 && !clearedEarlier(reconciled, entryId, reconciliation)) {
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
                         Set<JournalEntryId> reconciled) {
        requireTickedItemsStillHold(reconciliation, ledger, bankAccount, reconciled);
        reconciliation.complete();
    }

    /**
     * Completes the reconciliation even though a difference is left, by posting an adjustment entry
     * for it, dated on the statement date: the bank's ledger account against
     * {@code adjustmentAccount} (usually Reconciliation discrepancies). The adjustment is ticked off,
     * so the difference becomes zero. Use it only once the difference is understood to be small and
     * not worth chasing; a missing transaction should be added instead.
     *
     * @param adjustmentAccount an active base-currency account, not the bank's own
     * @param rates             exchange rates, used only when the bank account is in another currency
     * @return the posted adjustment entry to save, or empty if there was no difference
     * @throws IllegalStateException if a ticked item no longer matches the ledger, or the statement
     *                               date is in a closed period
     */
    public Optional<JournalEntry> completeWithAdjustment(ChartOfAccounts chart, Reconciliation reconciliation,
                                                         Ledger ledger, BankAccount bankAccount,
                                                         Set<JournalEntryId> reconciled, AccountId adjustmentAccount,
                                                         ExchangeRates rates) {
        Account bankLedger = requireSameBooks(chart, bankAccount);
        Objects.requireNonNull(adjustmentAccount, "adjustmentAccount");
        Objects.requireNonNull(rates, "rates");
        requireTickedItemsStillHold(reconciliation, ledger, bankAccount, reconciled);
        BigDecimal difference = reconciliation.difference();
        if (difference.signum() == 0) {
            reconciliation.complete();
            return Optional.empty();
        }
        Account adjustment = chart.find(adjustmentAccount).orElseThrow(() -> new IllegalArgumentException(
                "Account " + adjustmentAccount + " is not in the chart"));
        if (adjustment.id().equals(bankLedger.id())) {
            throw new IllegalArgumentException("The adjustment needs another account than the bank's own");
        }
        if (!adjustment.currency().equals(chart.baseCurrency())) {
            throw new IllegalArgumentException(adjustment + " must be in the base currency " + chart.baseCurrency().code());
        }

        LocalDate date = reconciliation.statementDate();
        // The statement shows more money than the cleared items: the bank's account goes up (a debit).
        Side bankSide = difference.signum() > 0 ? Side.DEBIT : Side.CREDIT;
        BigDecimal size = difference.abs();
        JournalEntry entry = JournalEntry.create(chart, date, "Reconciliation adjustment, statement ending " + date);
        BigDecimal base;
        if (bankLedger.currency().equals(chart.baseCurrency())) {
            base = size;
            entry.debitOrCredit(bankLedger, bankSide, size);
        } else {
            ExchangeRate rate = rates.require(bankLedger.currency(), chart.baseCurrency(), date);
            base = rate.convert(size);
            if (bankSide == Side.DEBIT) {
                entry.debit(bankLedger, size, rate);
            } else {
                entry.credit(bankLedger, size, rate);
            }
        }
        entry.debitOrCredit(adjustment, bankSide.opposite(), base);
        entry.post(chart);
        reconciliation.clear(new ReconciliationItem(entry.id(), date, entry.description(), difference));
        reconciliation.complete();
        return Optional.of(entry);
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

    private void requireTickedItemsStillHold(Reconciliation reconciliation, Ledger ledger, BankAccount bankAccount,
                                             Set<JournalEntryId> reconciled) {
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
    }

    /** Cleared by an earlier reconciliation; an entry ticked in {@code current} is not "earlier". */
    private static boolean clearedEarlier(Set<JournalEntryId> reconciled, JournalEntryId entryId, Reconciliation current) {
        return reconciled.contains(entryId) && !current.isCleared(entryId);
    }

    /** The statement's newest line, if the lines' order shows which end is newest. */
    private static Optional<StatementLine> newestLine(List<StatementLine> lines) {
        if (lines.isEmpty()) {
            return Optional.empty();
        }
        StatementLine first = lines.getFirst();
        StatementLine last = lines.getLast();
        if (first.date().isAfter(last.date())) {
            return Optional.of(first);   // newest first
        }
        if (last.date().isAfter(first.date()) || lines.size() == 1) {
            return Optional.of(last);    // oldest first
        }
        return Optional.empty();         // all on one day: the order does not show
    }

    /** Positive for money in, in the bank account's own currency. */
    private static BigDecimal signedAccountAmount(LedgerPosting posting) {
        BigDecimal amount = posting.foreignAmount().map(ForeignAmount::amount).filter(a -> a.signum() > 0)
                .orElse(posting.foreignAmount().isPresent() ? BigDecimal.ZERO : posting.amount());
        return posting.side() == Side.DEBIT ? amount : amount.negate();
    }

    private static Account requireSameBooks(ChartOfAccounts chart, BankAccount bankAccount) {
        Objects.requireNonNull(chart, "chart");
        Objects.requireNonNull(bankAccount, "bankAccount");
        if (!bankAccount.chartId().equals(chart.id())) {
            throw new IllegalArgumentException("The bank account belongs to another set of books");
        }
        return chart.find(bankAccount.accountId()).orElseThrow(() -> new IllegalArgumentException(
                "Ledger account of " + bankAccount + " is not in the chart"));
    }

    private static void requireSameAccount(BankAccount bankAccount, Reconciliation reconciliation) {
        Objects.requireNonNull(reconciliation, "reconciliation");
        if (!reconciliation.bankAccountId().equals(bankAccount.id())) {
            throw new IllegalArgumentException("The reconciliation belongs to another bank account");
        }
    }
}
