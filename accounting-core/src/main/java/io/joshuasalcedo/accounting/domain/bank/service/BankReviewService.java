package io.joshuasalcedo.accounting.domain.bank.service;

import io.joshuasalcedo.accounting.domain.Side;
import io.joshuasalcedo.accounting.domain.bank.entity.BankAccount;
import io.joshuasalcedo.accounting.domain.bank.entity.BankTransaction;
import io.joshuasalcedo.accounting.domain.bank.rule.AutoAcceptPolicy;
import io.joshuasalcedo.accounting.domain.bank.rule.AutoAddScope;
import io.joshuasalcedo.accounting.domain.bank.rule.EntryTemplate;
import io.joshuasalcedo.accounting.domain.bank.rule.ReviewSuggester;
import io.joshuasalcedo.accounting.domain.bank.rule.Suggestion;
import io.joshuasalcedo.accounting.domain.core.account.Account;
import io.joshuasalcedo.accounting.domain.core.account.AccountId;
import io.joshuasalcedo.accounting.domain.core.account.ChartOfAccounts;
import io.joshuasalcedo.accounting.domain.core.journal.ForeignAmount;
import io.joshuasalcedo.accounting.domain.core.journal.JournalEntry;
import io.joshuasalcedo.accounting.domain.core.journal.JournalLine;
import io.joshuasalcedo.accounting.domain.core.money.Currency;
import io.joshuasalcedo.accounting.domain.core.money.ExchangeRate;
import io.joshuasalcedo.accounting.domain.core.money.ExchangeRates;
import io.joshuasalcedo.accounting.domain.core.service.EntryLock;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Reviews imported bank transactions: adds them to the books, matches them to entries that already
 * exist, records transfers between your own accounts, excludes them, or undoes a review.
 *
 * <p>Adding turns an {@link EntryTemplate} into a journal entry: the bank's own ledger account on
 * the transaction's side, the template's accounts on the other side. Every account must be
 * available for the transaction: in the books, active, not the bank's own account, and in the
 * base currency (or, for a one-account template, the transaction's currency). The entry is posted
 * through the usual checks, so a closed period or an inactive account stops it and the
 * transaction stays waiting for review.
 *
 * <p>It works only on what it is given and loads or saves nothing. The caller saves what comes
 * back ({@link Reviewed#toSave()}) and publishes the recorded events.
 */
public final class BankReviewService {

    /**
     * What a review changed.
     *
     * @param transaction the reviewed bank transaction
     * @param entries     the journal entries made or changed: a new entry, or a voided entry and its reversal
     */
    public record Reviewed(BankTransaction transaction, List<JournalEntry> entries) {
        public Reviewed {
            Objects.requireNonNull(transaction, "transaction");
            entries = List.copyOf(entries);
        }

        /** The new journal entry, when the transaction was added. */
        public Optional<JournalEntry> entry() {
            return entries.stream().filter(e -> e.status() == JournalEntry.Status.POSTED && e.reversalOf().isEmpty())
                    .findFirst();
        }

        /** Everything that changed, to save: the entries, then the transaction. */
        public List<Object> toSave() {
            return java.util.stream.Stream.concat(entries.stream(), java.util.stream.Stream.of(transaction)).map(o -> (Object) o).toList();
        }
    }

    /**
     * What automatic review did with one transaction.
     *
     * @param suggestion the suggestion found, if any
     * @param reviewed   present only if it was added or excluded without a person
     */
    public record AutoReview(BankTransaction transaction, Optional<Suggestion> suggestion, Optional<Reviewed> reviewed) {
        public boolean waitsForReview() {
            return reviewed.isEmpty();
        }
    }

    // ---- add

    /**
     * Adds {@code transaction} to the books using {@code template}.
     *
     * @param rates exchange rates, used only when the bank account is in another currency than the books
     * @return the posted entry and the transaction, now ADDED
     * @throws IllegalArgumentException if an account is not available for this transaction
     * @throws IllegalStateException    if the transaction is already reviewed, or posting fails its checks
     */
    public Reviewed add(ChartOfAccounts chart, BankAccount bankAccount, BankTransaction transaction,
                        EntryTemplate template, ExchangeRates rates) {
        Account bankLedger = requireSameBooks(chart, bankAccount, transaction);
        requireForReview(transaction);
        Objects.requireNonNull(template, "template");
        Objects.requireNonNull(rates, "rates");

        Currency transactionCurrency = transaction.currency();
        boolean foreign = !transactionCurrency.equals(chart.baseCurrency());
        ExchangeRate rate = foreign ? rates.require(transactionCurrency, chart.baseCurrency(), transaction.date()) : null;
        BigDecimal size = transaction.amount().abs();

        JournalEntry entry = JournalEntry.create(chart, transaction.date(), memo(transaction, template));
        transaction.bankReference().ifPresent(entry::withReference);
        addLine(entry, bankLedger, transaction.side(), size, rate);

        List<EntryTemplate.PlannedLine> planned = template.linesFor(transaction);
        BigDecimal baseTotal = foreign ? rate.convert(size) : size;
        BigDecimal baseAllocated = BigDecimal.ZERO;
        for (int i = 0; i < planned.size(); i++) {
            EntryTemplate.PlannedLine line = planned.get(i);
            Account account = requireAvailable(chart, bankAccount, transaction, line.accountId(), planned.size());
            if (account.currency().equals(chart.baseCurrency())) {
                BigDecimal base = !foreign ? line.amount()
                        : i == planned.size() - 1 ? baseTotal.subtract(baseAllocated) : rate.convert(line.amount());
                baseAllocated = baseAllocated.add(base);
                entry.debitOrCredit(account, line.side(), base);
            } else {
                baseAllocated = baseAllocated.add(rate.convert(line.amount()));
                addLine(entry, account, line.side(), line.amount(), rate);
            }
        }
        entry.post(chart);
        transaction.markAdded(entry.id());
        return new Reviewed(transaction, List.of(entry));
    }

    /**
     * Records money moving between two of your own accounts, e.g. BDO to GCash, as one entry. The
     * other account's own statement line, when imported, should then be matched to this entry.
     * Both accounts must be in the same currency; for a conversion, add the transaction with a
     * template and book the exchange difference.
     */
    public Reviewed transfer(ChartOfAccounts chart, BankAccount bankAccount, BankTransaction transaction,
                             BankAccount otherBankAccount, ExchangeRates rates) {
        Objects.requireNonNull(otherBankAccount, "otherBankAccount");
        if (!otherBankAccount.chartId().equals(chart.id())) {
            throw new IllegalArgumentException(otherBankAccount + " belongs to another set of books");
        }
        if (otherBankAccount.equals(bankAccount)) {
            throw new IllegalArgumentException("A transfer needs two different bank accounts");
        }
        Account other = chart.find(otherBankAccount.accountId()).orElseThrow(() -> new IllegalArgumentException(
                "Ledger account of " + otherBankAccount + " is not in the chart"));
        if (!other.currency().equals(transaction.currency())) {
            throw new IllegalArgumentException("A transfer is between accounts in the same currency; "
                    + otherBankAccount + " is in " + other.currency().code() + ", this one in " + transaction.currency().code());
        }
        String memo = (transaction.isMoneyOut() ? "Transfer to " : "Transfer from ") + otherBankAccount;
        return add(chart, bankAccount, transaction, EntryTemplate.to(other.id()).withMemo(memo), rates);
    }

    // ---- suggestions

    /** A person accepts {@code suggestion}: adds or excludes the transaction as it says. */
    public Reviewed accept(ChartOfAccounts chart, BankAccount bankAccount, BankTransaction transaction,
                           Suggestion suggestion, ExchangeRates rates) {
        Objects.requireNonNull(suggestion, "suggestion");
        if (!suggestion.transactionId().equals(transaction.id())) {
            throw new IllegalArgumentException("The suggestion is for another bank transaction");
        }
        return switch (suggestion.kind()) {
            case ADD -> add(chart, bankAccount, transaction, suggestion.template(), rates);
            case EXCLUDE -> exclude(transaction, suggestion.excludeReason());
        };
    }

    /**
     * Asks {@code suggester} (e.g. rules, then an AI) and accepts the suggestion only if
     * {@code policy} allows it and every account is inside {@code scope}; otherwise the transaction
     * waits for review with the suggestion attached. A suggestion that fails the checks when added
     * (e.g. a closed period) also waits for review, rather than failing the whole run.
     */
    public AutoReview autoReview(ChartOfAccounts chart, BankAccount bankAccount, BankTransaction transaction,
                                 ReviewSuggester suggester, AutoAcceptPolicy policy, AutoAddScope scope,
                                 ExchangeRates rates) {
        Objects.requireNonNull(suggester, "suggester");
        Objects.requireNonNull(policy, "policy");
        Objects.requireNonNull(scope, "scope");
        if (transaction.status() != BankTransaction.Status.FOR_REVIEW) {
            return new AutoReview(transaction, Optional.empty(), Optional.empty());
        }
        Optional<Suggestion> suggestion = suggester.suggest(transaction);
        if (suggestion.isEmpty() || !policy.accepts(suggestion.get()) || !scope.allows(chart, transaction, suggestion.get())) {
            return new AutoReview(transaction, suggestion, Optional.empty());
        }
        try {
            return new AutoReview(transaction, suggestion, Optional.of(accept(chart, bankAccount, transaction, suggestion.get(), rates)));
        } catch (IllegalArgumentException | IllegalStateException e) {
            return new AutoReview(transaction, suggestion, Optional.empty());
        }
    }

    // ---- match, exclude, reopen

    /**
     * Matches {@code transaction} to {@code entry}, a journal entry already in the books, e.g. a
     * customer payment recorded from an invoice. The entry must be posted and have a line on this
     * bank's ledger account with the same side and amount, and must not already be matched from this
     * bank account.
     *
     * @param linked finds bank transactions already linked to an entry, e.g.
     *               {@code bankTransactionRepository::findByJournalEntry}
     */
    public Reviewed match(ChartOfAccounts chart, BankAccount bankAccount, BankTransaction transaction,
                          JournalEntry entry, LinkedBankTransactions linked) {
        Account bankLedger = requireSameBooks(chart, bankAccount, transaction);
        requireForReview(transaction);
        Objects.requireNonNull(entry, "entry");
        Objects.requireNonNull(linked, "linked");
        if (!entry.chartId().equals(chart.id())) {
            throw new IllegalArgumentException("The entry belongs to another set of books");
        }
        if (entry.status() != JournalEntry.Status.POSTED) {
            throw new IllegalStateException("Only a posted entry can be matched; this one is " + entry.status());
        }
        BigDecimal size = transaction.amount().abs();
        boolean fits = entry.lines().stream().anyMatch(line -> line.accountId().equals(bankLedger.id())
                && line.side() == transaction.side()
                && amountInAccountCurrency(line).compareTo(size) == 0);
        if (!fits) {
            throw new IllegalArgumentException("Entry " + entry.id().value() + " has no " + transaction.side()
                    + " of " + size.toPlainString() + " " + transaction.currency().code() + " on " + bankLedger);
        }
        linked.findByJournalEntry(entry.id()).stream()
                .filter(other -> !other.equals(transaction) && other.bankAccountId().equals(bankAccount.id()))
                .findFirst()
                .ifPresent(other -> {
                    throw new IllegalStateException("Entry " + entry.id().value() + " is already matched to " + other);
                });
        transaction.markMatched(entry.id());
        return new Reviewed(transaction, List.of());
    }

    /** Leaves {@code transaction} out of the books. */
    public Reviewed exclude(BankTransaction transaction, String reason) {
        Objects.requireNonNull(transaction, "transaction").exclude(reason);
        return new Reviewed(transaction, List.of());
    }

    /**
     * Undoes the review so the transaction waits for review again. If it was added, its entry is
     * voided by a reversal dated {@code date}; if it was matched or excluded, the books do not change.
     *
     * <p>A transaction whose entry is locked, e.g. reconciled, cannot be reopened.
     *
     * @param addedEntry the entry it was added to, when it was added; ignored otherwise
     * @param lock       says whether its entry is locked, e.g. {@code reconciledEntries.asEntryLock()}
     * @throws IllegalStateException if its entry is locked
     */
    public Reviewed reopen(ChartOfAccounts chart, BankTransaction transaction, JournalEntry addedEntry,
                           LocalDate date, String reason, EntryLock lock) {
        Objects.requireNonNull(transaction, "transaction");
        Objects.requireNonNull(lock, "lock");
        transaction.entryId().ifPresent(entryId -> lock.reasonLocked(entryId).ifPresent(why -> {
            throw new IllegalStateException("This transaction cannot be reopened: " + why);
        }));
        if (transaction.status() != BankTransaction.Status.ADDED) {
            transaction.reopen();
            return new Reviewed(transaction, List.of());
        }
        Objects.requireNonNull(addedEntry, "addedEntry");
        if (transaction.entryId().filter(addedEntry.id()::equals).isEmpty()) {
            throw new IllegalArgumentException("Entry " + addedEntry.id().value() + " is not the one this transaction was added to");
        }
        JournalEntry reversal = addedEntry.voidEntry(chart, date, reason);
        transaction.reopen();
        return new Reviewed(transaction, List.of(addedEntry, reversal));
    }

    // ---- checks and helpers

    private static Account requireSameBooks(ChartOfAccounts chart, BankAccount bankAccount, BankTransaction transaction) {
        Objects.requireNonNull(chart, "chart");
        Objects.requireNonNull(bankAccount, "bankAccount");
        Objects.requireNonNull(transaction, "transaction");
        if (!bankAccount.chartId().equals(chart.id()) || !transaction.chartId().equals(chart.id())) {
            throw new IllegalArgumentException("The bank account or transaction belongs to another set of books");
        }
        if (!transaction.bankAccountId().equals(bankAccount.id())) {
            throw new IllegalArgumentException("The transaction belongs to another bank account");
        }
        return chart.find(bankAccount.accountId()).orElseThrow(() -> new IllegalArgumentException(
                "Ledger account of " + bankAccount + " is not in the chart"));
    }

    private static void requireForReview(BankTransaction transaction) {
        if (transaction.status() != BankTransaction.Status.FOR_REVIEW) {
            throw new IllegalStateException("Bank transaction " + transaction.id().value() + " is already "
                    + transaction.status() + "; reopen it first");
        }
    }

    /** An account this transaction may be booked to. */
    private static Account requireAvailable(ChartOfAccounts chart, BankAccount bankAccount, BankTransaction transaction,
                                            AccountId accountId, int templateSize) {
        Account account = chart.find(accountId).orElseThrow(() -> new IllegalArgumentException(
                "Account " + accountId + " is not in the chart"));
        if (!account.isActive()) {
            throw new IllegalArgumentException("Account " + account + " is inactive");
        }
        if (account.id().equals(bankAccount.accountId())) {
            throw new IllegalArgumentException("Account " + account + " is the bank's own account; it cannot be the other side");
        }
        boolean base = account.currency().equals(chart.baseCurrency());
        boolean sameAsTransaction = account.currency().equals(transaction.currency());
        if (!base && !(sameAsTransaction && templateSize == 1)) {
            throw new IllegalArgumentException("Account " + account + " is in " + account.currency().code()
                    + "; the other side must be in " + chart.baseCurrency().code()
                    + (sameAsTransaction ? " when the transaction is split" : " or " + transaction.currency().code()));
        }
        return account;
    }

    private static void addLine(JournalEntry entry, Account account, Side side, BigDecimal amount, ExchangeRate rate) {
        if (rate == null || account.currency().equals(rate.to())) {
            entry.debitOrCredit(account, side, rate == null ? amount : rate.convert(amount));
        } else if (side == Side.DEBIT) {
            entry.debit(account, amount, rate);
        } else {
            entry.credit(account, amount, rate);
        }
    }

    private static BigDecimal amountInAccountCurrency(JournalLine line) {
        return line.foreignAmount().map(ForeignAmount::amount).filter(a -> a.signum() > 0).orElse(line.amount());
    }

    private static String memo(BankTransaction transaction, EntryTemplate template) {
        return template.memoIfAny()
                .or(() -> Optional.of(transaction.description()).filter(d -> !d.isBlank()))
                .orElse("Bank transaction on " + transaction.date());
    }
}
