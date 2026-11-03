package io.joshuasalcedo.accounting.application.dto;

import io.joshuasalcedo.accounting.domain.Side;
import io.joshuasalcedo.accounting.domain.core.Tag;
import io.joshuasalcedo.accounting.domain.core.account.AccountId;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;

/**
 * A business transaction to book, from outside the bank feed: a sale on credit, a bill, an accrual,
 * a commission earned, a payout. {@code AccountingService.record} turns it into one posted journal
 * entry.
 *
 * <p>The {@code key} makes recording safe to repeat: recording the same key in the same books
 * again does not book anything; it returns the entry the first one made. Use the id of whatever
 * caused the transaction, e.g. "invoice-INV-0042" or "payout-2026-01-acme", so a retry after a
 * timeout never books twice.
 *
 * @param key         the transaction's own id, unique in the books; at most 200 characters
 * @param reference   an outside document number to show and search by, e.g. "INV-0042"; may be null
 * @param tags        tags for every line, e.g. {@code principal=acme}; a line's own tag with the same key wins
 */
public record TransactionRecord(String key, LocalDate date, String description, String reference,
                                List<Line> lines, List<Tag> tags) {

    public static final int MAX_KEY_LENGTH = 200;

    /**
     * One line. For an account kept in another currency, {@code amount} is in that currency and is
     * converted at the day's exchange rate.
     */
    public record Line(AccountId accountId, Side side, BigDecimal amount, List<Tag> tags) {
        public Line {
            Objects.requireNonNull(accountId, "accountId");
            Objects.requireNonNull(side, "side");
            Objects.requireNonNull(amount, "amount");
            if (amount.signum() <= 0) {
                throw new IllegalArgumentException("A line's amount must be positive: " + amount);
            }
            tags = List.copyOf(tags == null ? List.of() : tags);
        }

        public static Line debit(AccountId accountId, BigDecimal amount, Tag... tags) {
            return new Line(accountId, Side.DEBIT, amount, List.of(tags));
        }

        public static Line credit(AccountId accountId, BigDecimal amount, Tag... tags) {
            return new Line(accountId, Side.CREDIT, amount, List.of(tags));
        }
    }

    public TransactionRecord {
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(date, "date");
        Objects.requireNonNull(description, "description");
        key = key.strip();
        if (key.isEmpty() || key.length() > MAX_KEY_LENGTH) {
            throw new IllegalArgumentException("A transaction key is 1 to " + MAX_KEY_LENGTH + " characters");
        }
        lines = List.copyOf(Objects.requireNonNull(lines, "lines"));
        if (lines.size() < 2) {
            throw new IllegalArgumentException("A transaction needs at least 2 lines");
        }
        tags = List.copyOf(tags == null ? List.of() : tags);
        reference = reference == null || reference.isBlank() ? null : reference.strip();
    }

    /** A transaction of just these lines, without a reference or tags. */
    public static TransactionRecord of(String key, LocalDate date, String description, Line... lines) {
        return new TransactionRecord(key, date, description, null, List.of(lines), List.of());
    }

    public TransactionRecord withReference(String reference) {
        return new TransactionRecord(key, date, description, reference, lines, tags);
    }

    public TransactionRecord withTags(Tag... tags) {
        return new TransactionRecord(key, date, description, reference, lines, Tag.merge(this.tags, List.of(tags)));
    }
}
