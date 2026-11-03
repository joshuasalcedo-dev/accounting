package io.joshuasalcedo.accounting.domain.bank.entity;

import io.joshuasalcedo.accounting.domain.Aggregate;
import io.joshuasalcedo.accounting.domain.DomainClock;
import io.joshuasalcedo.accounting.domain.Side;
import io.joshuasalcedo.accounting.domain.bank.BankTransactionEvent;
import io.joshuasalcedo.accounting.domain.core.account.ChartOfAccountsId;
import io.joshuasalcedo.accounting.domain.core.journal.JournalEntryId;
import io.joshuasalcedo.accounting.domain.core.money.Currency;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Objects;
import java.util.Optional;

/**
 * One line from a bank, e-wallet or card statement: what the bank says happened. It is not in
 * the books until it is reviewed:
 * <ul>
 *   <li><b>added</b>: a new journal entry was made from it;</li>
 *   <li><b>matched</b>: it confirms a journal entry that already existed;</li>
 *   <li><b>excluded</b>: it is left out, e.g. a duplicate or a personal transaction.</li>
 * </ul>
 *
 * <p>The amount is from the business's point of view: positive is money in (a deposit, a refund,
 * a payment onto a card), negative is money out (a payment, a withdrawal, a card purchase). It is
 * in the bank account's currency.
 *
 * <p>The import key identifies the line within its bank account, so importing the same statement
 * again adds nothing.
 */
public final class BankTransaction extends Aggregate<BankTransactionId, BankTransactionEvent> {

    public enum Status {
        /** Imported, not yet in the books. */
        FOR_REVIEW,
        /** A new journal entry was made from it. */
        ADDED,
        /** It confirms a journal entry that already existed. */
        MATCHED,
        /** Left out of the books. */
        EXCLUDED
    }

    private final ChartOfAccountsId chartId;
    private final BankAccountId bankAccountId;
    private final LocalDate date;
    private final BigDecimal amount;
    private final Currency currency;
    private final String description;
    private final String bankReference; // null if the bank gave none
    private final String importKey;
    private Status status = Status.FOR_REVIEW;
    private JournalEntryId entryId; // set when ADDED or MATCHED
    private String excludedReason; // set when EXCLUDED

    /** The longest description kept; a longer one from a statement is cut to this. */
    public static final int MAX_DESCRIPTION_LENGTH = 1000;

    private BankTransaction(BankTransactionId id, ChartOfAccountsId chartId, BankAccountId bankAccountId,
                            LocalDate date, BigDecimal amount, Currency currency, String description,
                            String bankReference, String importKey) {
        super(id);
        this.chartId = Objects.requireNonNull(chartId, "chartId");
        this.bankAccountId = Objects.requireNonNull(bankAccountId, "bankAccountId");
        this.date = Objects.requireNonNull(date, "date");
        this.amount = Objects.requireNonNull(amount, "amount");
        this.currency = Objects.requireNonNull(currency, "currency");
        String text = Objects.requireNonNull(description, "description").strip();
        this.description = text.length() <= MAX_DESCRIPTION_LENGTH ? text : text.substring(0, MAX_DESCRIPTION_LENGTH);
        this.bankReference = bankReference == null || bankReference.isBlank() ? null : bankReference.strip();
        this.importKey = Objects.requireNonNull(importKey, "importKey");
        if (amount.signum() == 0) {
            throw new IllegalArgumentException("A bank transaction needs an amount other than zero");
        }
        if (amount.stripTrailingZeros().scale() > currency.decimalPlaces()) {
            throw new IllegalArgumentException(amount + " has more decimals than " + currency.code() + " allows");
        }
        if (importKey.isBlank()) {
            throw new IllegalArgumentException("A bank transaction needs an import key");
        }
    }

    /**
     * A newly imported line for {@code bankAccount}, waiting for review. Records
     * {@code BankTransactionImported}. Import statements through {@code BankStatementImport},
     * which works out the import key and skips lines already imported.
     */
    public static BankTransaction imported(BankAccount bankAccount, Currency currency, LocalDate date,
                                           BigDecimal amount, String description, String bankReference,
                                           String importKey) {
        Objects.requireNonNull(bankAccount, "bankAccount");
        BankTransaction transaction = new BankTransaction(BankTransactionId.newId(), bankAccount.chartId(),
                bankAccount.id(), date, amount, currency, description, bankReference, importKey);
        transaction.recordEvent(new BankTransactionEvent.BankTransactionImported(transaction.id(),
                transaction.bankAccountId, transaction.snapshot(), DomainClock.now()));
        return transaction;
    }

    // ---- review

    /** Records that a new journal entry, {@code entryId}, was made from this line. */
    public void markAdded(JournalEntryId entryId) {
        requireForReview();
        this.entryId = Objects.requireNonNull(entryId, "entryId");
        this.status = Status.ADDED;
        recordEvent(new BankTransactionEvent.BankTransactionAdded(id(), bankAccountId, entryId, DomainClock.now()));
    }

    /** Records that this line confirms {@code entryId}, a journal entry that already existed. */
    public void markMatched(JournalEntryId entryId) {
        requireForReview();
        this.entryId = Objects.requireNonNull(entryId, "entryId");
        this.status = Status.MATCHED;
        recordEvent(new BankTransactionEvent.BankTransactionMatched(id(), bankAccountId, entryId, DomainClock.now()));
    }

    /** Leaves this line out of the books. */
    public void exclude(String reason) {
        requireForReview();
        Objects.requireNonNull(reason, "reason");
        if (reason.isBlank()) {
            throw new IllegalArgumentException("A reason is needed to exclude a bank transaction");
        }
        this.excludedReason = reason.strip();
        this.status = Status.EXCLUDED;
        recordEvent(new BankTransactionEvent.BankTransactionExcluded(id(), bankAccountId, excludedReason,
                DomainClock.now()));
    }

    /**
     * Undoes the review, so the line waits for review again. If it had been added, the journal
     * entry made from it should be voided; the event names it.
     *
     * @throws IllegalStateException if it is not reviewed yet
     */
    public void reopen() {
        if (status == Status.FOR_REVIEW) {
            throw new IllegalStateException("Bank transaction " + id().value() + " is not reviewed yet");
        }
        Status previous = status;
        JournalEntryId previousEntry = entryId;
        status = Status.FOR_REVIEW;
        entryId = null;
        excludedReason = null;
        recordEvent(new BankTransactionEvent.BankTransactionReopened(id(), bankAccountId, previous, previousEntry,
                DomainClock.now()));
    }

    private void requireForReview() {
        if (status != Status.FOR_REVIEW) {
            throw new IllegalStateException("Bank transaction " + id().value() + " is already " + status
                    + "; reopen it first");
        }
    }

    // ---- queries

    public ChartOfAccountsId chartId() { return chartId; }
    public BankAccountId bankAccountId() { return bankAccountId; }
    public LocalDate date() { return date; }

    /** Positive is money in, negative is money out, in {@link #currency()}. */
    public BigDecimal amount() { return amount; }

    public Currency currency() { return currency; }
    public String description() { return description; }
    public Optional<String> bankReference() { return Optional.ofNullable(bankReference); }
    public String importKey() { return importKey; }
    public Status status() { return status; }

    /** The journal entry it was added or matched to. */
    public Optional<JournalEntryId> entryId() { return Optional.ofNullable(entryId); }

    public Optional<String> excludedReason() { return Optional.ofNullable(excludedReason); }

    public boolean isMoneyIn() { return amount.signum() > 0; }

    public boolean isMoneyOut() { return amount.signum() < 0; }

    /**
     * The side this transaction posts to the bank's own ledger account: money in is a debit, money
     * out is a credit. That holds for a credit card too: a payment onto it (money in) lowers what is
     * owed, which is a debit to the card account.
     */
    public Side side() { return isMoneyIn() ? Side.DEBIT : Side.CREDIT; }

    /**
     * The side of the other account(s) in the entry, the one chosen when reviewing: the opposite of
     * {@link #side()}. Money out is a debit to e.g. an expense; money in is a credit to e.g. income.
     */
    public Side counterSide() { return side().opposite(); }

    // ---- storage

    /** Everything needed to store a bank transaction and {@link #restore} it later. */
    public record Snapshot(BankTransactionId id, ChartOfAccountsId chartId, BankAccountId bankAccountId,
                           LocalDate date, BigDecimal amount, Currency currency, String description,
                           String bankReference, String importKey, Status status, JournalEntryId entryId,
                           String excludedReason, long version) {
    }

    public Snapshot snapshot() {
        return new Snapshot(id(), chartId, bankAccountId, date, amount, currency, description, bankReference,
                importKey, status, entryId, excludedReason, version());
    }

    /**
     * Rebuilds a stored bank transaction, without events.
     *
     * @throws IllegalArgumentException if the stored status does not fit what it holds
     */
    public static BankTransaction restore(Snapshot s) {
        Objects.requireNonNull(s, "snapshot");
        BankTransaction t = new BankTransaction(s.id(), s.chartId(), s.bankAccountId(), s.date(), s.amount(),
                s.currency(), s.description(), s.bankReference(), s.importKey());
        t.status = Objects.requireNonNull(s.status(), "status");
        t.entryId = s.entryId();
        t.excludedReason = s.excludedReason();
        boolean hasEntry = t.status == Status.ADDED || t.status == Status.MATCHED;
        if (hasEntry != (t.entryId != null) || (t.status == Status.EXCLUDED) != (t.excludedReason != null)) {
            throw new IllegalArgumentException("Stored bank transaction " + s.id().value()
                    + " is " + s.status() + " but its entry or reason does not fit");
        }
        t.restoreVersion(s.version());
        return t;
    }

    @Override
    public String toString() {
        return date + " " + amount.toPlainString() + " " + currency.code() + " " + description;
    }
}
