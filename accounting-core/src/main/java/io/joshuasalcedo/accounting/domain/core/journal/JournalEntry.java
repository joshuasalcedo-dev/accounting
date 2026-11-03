package io.joshuasalcedo.accounting.domain.core.journal;

import io.joshuasalcedo.accounting.domain.core.Tag;
import io.joshuasalcedo.accounting.domain.DomainClock;
import io.joshuasalcedo.accounting.domain.Aggregate;
import io.joshuasalcedo.accounting.domain.Side;
import io.joshuasalcedo.accounting.domain.core.TransactionId;
import io.joshuasalcedo.accounting.domain.core.account.Account;
import io.joshuasalcedo.accounting.domain.core.account.AccountCategory;
import io.joshuasalcedo.accounting.domain.core.account.ChartOfAccounts;
import io.joshuasalcedo.accounting.domain.core.account.ChartOfAccountsId;
import io.joshuasalcedo.accounting.domain.core.money.Currency;
import io.joshuasalcedo.accounting.domain.core.money.ExchangeRate;
import io.joshuasalcedo.accounting.domain.core.money.FiatCurrency;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * A dated set of debit and credit lines that must balance.
 *
 * <p>An entry belongs to one set of books: the chart of accounts it is created for. Account
 * codes are only unique within a chart, so it can only be posted to, and read by a ledger of, that
 * chart.
 *
 * <p>Start one with {@link #create}, add lines with {@link #debit} and {@link #credit}, then
 * {@link #post} it against its chart of accounts. Posting checks it against the chart (the period
 * is open, every account is in the chart and active, the currency is the books' base currency),
 * checks that it balances, locks it and records {@link JournalEvent.EntryPosted}.
 *
 * <p>A posted entry is never changed. It is corrected with {@link #voidEntry}, which posts its
 * mirror image and marks it voided; both stay on the books.
 *
 * <p>An entry is kept in the books' base currency and balances in it. A line on an account in
 * another currency gives the foreign amount and the exchange rate; the base amount is worked out
 * from them and stored, so the rate used that day stays on record.
 *
 * <p>It may point back to the transaction that created it. Adjusting, closing and opening
 * entries have none. It may also carry a reference id: the number of the outside document it
 * records, such as an invoice, official receipt or bank reference.
 */
public final class JournalEntry extends Aggregate<JournalEntryId, JournalEvent> {

    public enum Status {
        /** Lines can still be added; it may not balance yet. */
        DRAFT,
        /** Balanced, locked and on the books. */
        POSTED,
        /** Cancelled by a reversing entry; still on the books, alongside its reversal. */
        VOIDED
    }

    /** What the entry is for. Reports treat closing entries differently. */
    public enum Kind {
        /** An ordinary entry: a sale, a bill, a bank transaction, an adjustment. */
        STANDARD,
        /**
         * A year-end closing entry: moves the year's income and expenses into retained earnings.
         * The income statement leaves it out, so the year's results still show after closing.
         */
        CLOSING
    }

    /** The longest reference id allowed. */
    public static final int MAX_REFERENCE_LENGTH = 100;

    /** The longest description allowed. */
    public static final int MAX_DESCRIPTION_LENGTH = 500;

    /** {@code text} cut to fit a description, ending in "…" when it was cut. */
    public static String fitDescription(String text) {
        String trimmed = Objects.requireNonNull(text, "text").strip();
        return trimmed.length() <= MAX_DESCRIPTION_LENGTH ? trimmed
                : trimmed.substring(0, MAX_DESCRIPTION_LENGTH - 1).strip() + "…";
    }

    private final ChartOfAccountsId chartId;
    private final LocalDate date;
    private final String description;
    private final FiatCurrency currency;
    private final TransactionId transactionId; // null when not created by a transaction
    private final List<JournalLine> lines = new ArrayList<>();
    private String referenceId; // null when none was given
    private Status status = Status.DRAFT;
    private JournalEntryId reversalOf; // the entry this one reverses, if it is a reversal
    private JournalEntryId reversedBy; // the reversal, once this entry is voided
    private Kind kind = Kind.STANDARD;
    private List<Tag> entryTags = List.of(); // given to every line; only while a draft

    private JournalEntry(JournalEntryId id, ChartOfAccountsId chartId, LocalDate date, String description,
                         FiatCurrency currency, TransactionId transactionId) {
        super(id);
        this.chartId = Objects.requireNonNull(chartId, "chartId");
        this.date = Objects.requireNonNull(date, "date");
        this.description = requireDescription(description);
        this.currency = Objects.requireNonNull(currency, "currency");
        if (currency.isUnknown()) {
            throw new IllegalArgumentException("A journal entry needs a real currency, not " + currency);
        }
        this.transactionId = transactionId;
    }

    /**
     * A new, empty draft in {@code chart}'s books, not created by a transaction, such as an
     * adjusting entry. It is kept in the chart's base currency.
     */
    public static JournalEntry create(ChartOfAccounts chart, LocalDate date, String description) {
        Objects.requireNonNull(chart, "chart");
        return new JournalEntry(JournalEntryId.newId(), chart.id(), date, description, chart.baseCurrency(), null);
    }

    /** A new, empty draft in {@code chart}'s books, recording {@code transactionId}. */
    public static JournalEntry create(ChartOfAccounts chart, LocalDate date, String description,
                                      TransactionId transactionId) {
        Objects.requireNonNull(chart, "chart");
        return new JournalEntry(JournalEntryId.newId(), chart.id(), date, description, chart.baseCurrency(),
                Objects.requireNonNull(transactionId, "transactionId"));
    }

    /**
     * A new, empty closing entry dated {@code yearEnd}; see {@link Kind#CLOSING}. Fill it with
     * {@link #closeOut} and one line on retained earnings. Usually drafted by {@code YearEndClosing}.
     */
    public static JournalEntry closing(ChartOfAccounts chart, LocalDate yearEnd, String description) {
        JournalEntry entry = create(chart, yearEnd, description);
        entry.kind = Kind.CLOSING;
        return entry;
    }

    // ---- building

    /**
     * Sets the reference id, trimmed: the number of the outside document this entry records, e.g.
     * "INV-0001" or "OR 12345". Only while the entry is a draft.
     *
     * @throws IllegalArgumentException if it is blank or longer than {@value #MAX_REFERENCE_LENGTH}
     */
    public JournalEntry withReference(String referenceId) {
        ensureDraft();
        this.referenceId = requireReference(referenceId);
        return this;
    }

    /**
     * Tags every line of the entry, those already added and those added later, e.g.
     * {@code tagAll(Tag.of("principal", "acme"))}. A line's own tag with the same key wins.
     */
    public JournalEntry tagAll(Tag... tags) {
        ensureDraft();
        List<Tag> added = List.of(tags);
        entryTags = Tag.merge(entryTags, added);
        lines.replaceAll(line -> line.withDefaultTags(added));
        return this;
    }

    /** Debits an account kept in the base currency. */
    public JournalEntry debit(Account account, BigDecimal amount) {
        return add(account, amount, Side.DEBIT);
    }

    /** Debits an account kept in the base currency, tagging the line. */
    public JournalEntry debit(Account account, BigDecimal amount, Tag... tags) {
        return tagLast(debit(account, amount), tags);
    }

    /** Credits an account kept in the base currency, tagging the line. */
    public JournalEntry credit(Account account, BigDecimal amount, Tag... tags) {
        return tagLast(credit(account, amount), tags);
    }

    /** Debits or credits an account kept in the base currency, tagging the line. */
    public JournalEntry debitOrCredit(Account account, Side side, BigDecimal amount, Tag... tags) {
        return tagLast(debitOrCredit(account, side, amount), tags);
    }

    /** Debits an account kept in another currency, tagging the line. */
    public JournalEntry debit(Account account, BigDecimal foreignAmount, ExchangeRate rate, Tag... tags) {
        return tagLast(debit(account, foreignAmount, rate), tags);
    }

    /** Credits an account kept in another currency, tagging the line. */
    public JournalEntry credit(Account account, BigDecimal foreignAmount, ExchangeRate rate, Tag... tags) {
        return tagLast(credit(account, foreignAmount, rate), tags);
    }

    private JournalEntry tagLast(JournalEntry entry, Tag[] tags) {
        int last = lines.size() - 1;
        lines.set(last, lines.get(last).withTags(List.of(tags)));
        return entry;
    }

    /** Adds a line, with the entry's tags. */
    private void addLine(JournalLine line) {
        lines.add(entryTags.isEmpty() ? line : line.withDefaultTags(entryTags));
    }

    /** Credits an account kept in the base currency. */
    public JournalEntry credit(Account account, BigDecimal amount) {
        return add(account, amount, Side.CREDIT);
    }

    /** Debits or credits an account kept in the base currency, by {@code side}. */
    public JournalEntry debitOrCredit(Account account, Side side, BigDecimal amount) {
        return add(account, amount, Objects.requireNonNull(side, "side"));
    }

    /**
     * Debits an account kept in another currency: {@code foreignAmount} in the account's currency,
     * converted to the base currency at {@code rate}.
     */
    public JournalEntry debit(Account account, BigDecimal foreignAmount, ExchangeRate rate) {
        return addForeign(account, foreignAmount, rate, Side.DEBIT);
    }

    /** Credits an account kept in another currency; see {@link #debit(Account, BigDecimal, ExchangeRate)}. */
    public JournalEntry credit(Account account, BigDecimal foreignAmount, ExchangeRate rate) {
        return addForeign(account, foreignAmount, rate, Side.CREDIT);
    }

    /**
     * Changes only the base amount of a foreign-currency account, leaving its foreign amount as it
     * is. Used to revalue a foreign balance at the closing rate.
     */
    public JournalEntry revalue(Account account, Side side, BigDecimal baseAmount) {
        ensureDraft();
        Objects.requireNonNull(account, "account");
        Objects.requireNonNull(side, "side");
        if (account.currency().equals(currency)) {
            throw new IllegalArgumentException("Account " + account.id() + " is in the base currency "
                    + currency.code() + "; only foreign-currency accounts are revalued");
        }
        requireDecimals(baseAmount, currency);
        addLine(new JournalLine(account.id(), baseAmount, side, ForeignAmount.revaluation(account.currency())));
        return this;
    }

    /**
     * Empties an income or expense account at year end: {@code baseAmount} in the base currency
     * and, for an account kept in another currency, {@code foreignAmount} in that currency, so both
     * of its balances reach zero. Only on a closing entry. The account may be inactive.
     *
     * @param foreignAmount the account's own-currency balance; null for a base-currency account
     */
    public JournalEntry closeOut(Account account, Side side, BigDecimal baseAmount, BigDecimal foreignAmount) {
        ensureDraft();
        if (kind != Kind.CLOSING) {
            throw new IllegalStateException("Only a closing entry closes out accounts");
        }
        Objects.requireNonNull(account, "account");
        Objects.requireNonNull(side, "side");
        if (account.category() != AccountCategory.REVENUE && account.category() != AccountCategory.EXPENSE) {
            throw new IllegalArgumentException("Only income and expense accounts are closed out; " + account
                    + " is " + account.category().singular());
        }
        requireDecimals(baseAmount, currency);
        ForeignAmount foreign = null;
        if (!account.currency().equals(currency)) {
            BigDecimal own = foreignAmount == null ? BigDecimal.ZERO : foreignAmount;
            requireDecimals(own, account.currency());
            foreign = own.signum() == 0 ? ForeignAmount.revaluation(account.currency())
                    : new ForeignAmount(account.currency(), own, new ExchangeRate(account.currency(), currency,
                    baseAmount.divide(own, 10, java.math.RoundingMode.HALF_EVEN), date));
        } else if (foreignAmount != null) {
            throw new IllegalArgumentException("Account " + account.id() + " is in the base currency; it has no foreign amount");
        }
        addLine(new JournalLine(account.id(), baseAmount, side, foreign));
        return this;
    }

    private JournalEntry add(Account account, BigDecimal amount, Side side) {
        ensureDraft();
        requireActive(account);
        if (!account.currency().equals(currency)) {
            throw new IllegalArgumentException("Account " + account.id() + " is in " + account.currency().code()
                    + "; give the " + account.currency().code() + " amount and the exchange rate to "
                    + currency.code());
        }
        requireDecimals(amount, currency);
        addLine(new JournalLine(account.id(), amount, side, null)); // checks the amount is positive
        return this;
    }

    private JournalEntry addForeign(Account account, BigDecimal foreignAmount, ExchangeRate rate, Side side) {
        ensureDraft();
        requireActive(account);
        Objects.requireNonNull(foreignAmount, "foreignAmount");
        Objects.requireNonNull(rate, "rate");
        if (account.currency().equals(currency)) {
            throw new IllegalArgumentException("Account " + account.id() + " is in the base currency "
                    + currency.code() + "; no exchange rate is needed");
        }
        if (!rate.from().equals(account.currency()) || !rate.to().equals(currency)) {
            throw new IllegalArgumentException("Account " + account.id() + " needs a rate from "
                    + account.currency().code() + " to " + currency.code() + ", got " + rate);
        }
        if (foreignAmount.signum() <= 0) {
            throw new IllegalArgumentException("Amount must be positive: " + foreignAmount);
        }
        requireDecimals(foreignAmount, account.currency());
        BigDecimal baseAmount = rate.convert(foreignAmount);
        if (baseAmount.signum() <= 0) {
            throw new IllegalArgumentException(foreignAmount + " " + account.currency().code()
                    + " is worth nothing in " + currency.code() + " at " + rate);
        }
        addLine(new JournalLine(account.id(), baseAmount, side,
                new ForeignAmount(account.currency(), foreignAmount, rate)));
        return this;
    }

    // ---- lifecycle

    /**
     * Posts the entry: checks it against {@code chart}, checks that it has at least 2 lines and
     * balances, then locks it and records {@link JournalEvent.EntryPosted}.
     *
     * @throws IllegalStateException    if it is not a draft, the period is closed, it has fewer than
     *                                  2 lines or it does not balance
     * @throws IllegalArgumentException if it belongs to another chart, or a line's account is not
     *                                  in the chart, inactive or in another currency
     */
    public void post(ChartOfAccounts chart) {
        post(chart, kind != Kind.CLOSING); // a closing entry also empties inactive accounts
    }

    private void post(ChartOfAccounts chart, boolean requireActiveAccounts) {
        ensureDraft();
        Objects.requireNonNull(chart, "chart");
        if (!chart.id().equals(chartId)) {
            throw new IllegalArgumentException("Journal entry " + id().value()
                    + " belongs to another set of books (chart " + chartId.value() + ")");
        }
        if (!currency.equals(chart.baseCurrency())) {
            throw new IllegalArgumentException("This entry is in " + currency.code() + " but the books are in "
                    + chart.baseCurrency().code());
        }
        if (chart.isClosed(date)) {
            throw new IllegalStateException("The books are closed through " + chart.closedThrough().orElseThrow()
                    + "; an entry dated " + date + " cannot be posted");
        }
        for (JournalLine line : lines) {
            Account account = chart.find(line.accountId()).orElseThrow(() -> new IllegalArgumentException(
                    "Account " + line.accountId() + " is not in the chart"));
            if (requireActiveAccounts && !account.isActive()) {
                throw new IllegalArgumentException("Account " + account.id() + " is inactive");
            }
            Currency lineCurrency = line.foreignAmount().map(ForeignAmount::currency).orElse(currency);
            if (!lineCurrency.equals(account.currency())) {
                throw new IllegalArgumentException("Account " + account.id() + " is in " + account.currency().code()
                        + " but its line is in " + lineCurrency.code());
            }
        }
        if (lines.size() < 2) {
            throw new IllegalStateException("A journal entry needs at least 2 lines");
        }
        if (!isBalanced()) {
            throw new IllegalStateException(
                    "Not balanced: debits " + totalDebits() + ", credits " + totalCredits());
        }
        status = Status.POSTED;
        recordEvent(new JournalEvent.EntryPosted(id(), chartId, date, description, kind, totalDebits(), currency,
                transactionId, referenceId, reversalOf, lines, DomainClock.now()));
    }

    /**
     * Cancels this posted entry by posting its mirror image, dated {@code date}: every debit
     * becomes a credit and the other way round, with the same amounts and rates. This entry is
     * marked voided; both stay on the books. Date the reversal in an open period, usually today.
     *
     * @return the reversing entry, already posted; save it along with this one
     * @throws IllegalStateException    if this entry is not posted, or {@code date} is in a closed period
     * @throws IllegalArgumentException if the reason is blank
     */
    public JournalEntry voidEntry(ChartOfAccounts chart, LocalDate date, String reason) {
        if (status != Status.POSTED) {
            throw new IllegalStateException("Only a posted entry can be voided; this one is " + status);
        }
        Objects.requireNonNull(reason, "reason");
        if (reason.isBlank()) {
            throw new IllegalArgumentException("A reason is needed to void an entry");
        }
        JournalEntry reversal = new JournalEntry(JournalEntryId.newId(), chartId, date,
                fitDescription("Reversal of " + description + " (" + reason.strip() + ")"), currency, transactionId);
        reversal.referenceId = referenceId;
        reversal.reversalOf = id();
        reversal.kind = kind;
        for (JournalLine line : lines) {
            reversal.lines.add(new JournalLine(line.accountId(), line.amount(), line.side().opposite(), line.foreign(),
                    line.tags()));
        }
        reversal.post(chart, false); // an account deactivated since can still be reversed

        status = Status.VOIDED;
        reversedBy = reversal.id();
        recordEvent(new JournalEvent.EntryVoided(id(), chartId, reversal.id(), reason.strip(), DomainClock.now()));
        return reversal;
    }

    private void ensureDraft() {
        if (status != Status.DRAFT) {
            throw new IllegalStateException("Journal entry " + id().value() + " is already " + status);
        }
    }

    // ---- queries

    public BigDecimal totalDebits() {
        return total(Side.DEBIT);
    }

    public BigDecimal totalCredits() {
        return total(Side.CREDIT);
    }

    public boolean isBalanced() {
        return totalDebits().compareTo(totalCredits()) == 0;
    }

    /** Whether the entry is on the books: posted or voided. Drafts are not. */
    public boolean affectsLedger() {
        return status != Status.DRAFT;
    }

    private BigDecimal total(Side side) {
        return lines.stream()
                .filter(l -> l.side() == side)
                .map(JournalLine::amount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    /** The chart of accounts (the books) this entry belongs to. */
    public ChartOfAccountsId chartId() { return chartId; }

    public LocalDate date() { return date; }
    public String description() { return description; }
    public Status status() { return status; }
    public List<JournalLine> lines() { return Collections.unmodifiableList(lines); }
    public Optional<TransactionId> transactionId() { return Optional.ofNullable(transactionId); }

    /** The outside document number, if one was given. */
    public Optional<String> referenceId() { return Optional.ofNullable(referenceId); }

    /** The base currency the entry is kept and balanced in. */
    public FiatCurrency currency() { return currency; }

    /** The entry this one reverses, if it is a reversal. */
    public Optional<JournalEntryId> reversalOf() { return Optional.ofNullable(reversalOf); }

    /** The entry that reversed this one, once it is voided. */
    public Optional<JournalEntryId> reversedBy() { return Optional.ofNullable(reversedBy); }

    public Kind kind() { return kind; }

    public boolean isClosing() { return kind == Kind.CLOSING; }

    // ---- storage

    /**
     * Everything needed to store an entry and {@link #restore} it later.
     *
     * @param transactionId null when none
     * @param referenceId   null when none
     * @param reversalOf    null unless this entry is a reversal
     * @param reversedBy    null unless this entry is voided
     * @param kind          standard or closing
     * @param version       the stored version; see {@link #version()}
     */
    public record Snapshot(JournalEntryId id, ChartOfAccountsId chartId, LocalDate date, String description,
                           FiatCurrency currency,
                           TransactionId transactionId, String referenceId, List<JournalLine> lines,
                           Status status, JournalEntryId reversalOf, JournalEntryId reversedBy, Kind kind,
                           long version) {
        public Snapshot {
            lines = List.copyOf(Objects.requireNonNull(lines, "lines"));
            Objects.requireNonNull(kind, "kind");
        }
    }

    public Snapshot snapshot() {
        return new Snapshot(id(), chartId, date, description, currency, transactionId, referenceId, lines, status,
                reversalOf, reversedBy, kind, version());
    }

    /**
     * Rebuilds a stored entry, without recording events.
     *
     * @throws IllegalArgumentException if the stored state is not consistent: an entry on the books
     *                                  that does not balance or has fewer than 2 lines, a voided
     *                                  entry without its reversal, or a draft that says it was
     *                                  voided
     */
    public static JournalEntry restore(Snapshot s) {
        Objects.requireNonNull(s, "snapshot");
        JournalEntry entry = new JournalEntry(s.id(), s.chartId(), s.date(), s.description(), s.currency(),
                s.transactionId());
        entry.lines.addAll(s.lines());
        entry.referenceId = s.referenceId() == null ? null : requireReference(s.referenceId());
        entry.status = Objects.requireNonNull(s.status(), "status");
        entry.reversalOf = s.reversalOf();
        entry.reversedBy = s.reversedBy();
        entry.kind = s.kind();
        entry.restoreVersion(s.version());
        if (entry.affectsLedger() && (entry.lines.size() < 2 || !entry.isBalanced())) {
            throw new IllegalArgumentException("Stored entry " + s.id().value() + " is " + s.status()
                    + " but does not balance or has fewer than 2 lines");
        }
        if ((entry.status == Status.VOIDED) != (entry.reversedBy != null)) {
            throw new IllegalArgumentException("Stored entry " + s.id().value()
                    + ": only a voided entry has a reversal, and it must have one");
        }
        return entry;
    }

    // ---- checks

    private static String requireDescription(String description) {
        Objects.requireNonNull(description, "description");
        String trimmed = description.strip();
        if (trimmed.isEmpty()) {
            throw new IllegalArgumentException("A journal entry needs a description");
        }
        if (trimmed.length() > MAX_DESCRIPTION_LENGTH) {
            throw new IllegalArgumentException("A description must be at most " + MAX_DESCRIPTION_LENGTH + " characters");
        }
        return trimmed;
    }

    private static String requireReference(String referenceId) {
        Objects.requireNonNull(referenceId, "referenceId");
        String trimmed = referenceId.strip();
        if (trimmed.isEmpty()) {
            throw new IllegalArgumentException("Reference id must not be blank");
        }
        if (trimmed.length() > MAX_REFERENCE_LENGTH) {
            throw new IllegalArgumentException("Reference id must be at most " + MAX_REFERENCE_LENGTH
                    + " characters: " + trimmed);
        }
        return trimmed;
    }

    private static void requireActive(Account account) {
        Objects.requireNonNull(account, "account");
        if (!account.isActive()) {
            throw new IllegalArgumentException("Account " + account.id() + " is inactive");
        }
    }

    private static void requireDecimals(BigDecimal amount, Currency currency) {
        Objects.requireNonNull(amount, "amount");
        if (amount.stripTrailingZeros().scale() > currency.decimalPlaces()) {
            throw new IllegalArgumentException(amount + " has more decimals than " + currency.code() + " allows");
        }
    }
}
