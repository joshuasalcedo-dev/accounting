package io.joshuasalcedo.accounting.domain.core.journal;

import java.util.List;
import java.util.Collection;
import io.joshuasalcedo.accounting.domain.core.Tag;
import io.joshuasalcedo.accounting.domain.Side;
import io.joshuasalcedo.accounting.domain.core.account.AccountId;

import java.math.BigDecimal;
import java.util.Objects;
import java.util.Optional;

/**
 * One line of a journal entry: an amount debited or credited to one account. The amount is always
 * positive, in the entry's base currency; the side says which way it goes.
 *
 * @param accountId the account
 * @param amount    the amount in the base currency
 * @param side      debit or credit
 * @param foreign   the amount in the account's own currency, when that is not the base currency;
 *                  null for base-currency accounts
 * @param tags      labels for slicing reports, e.g. {@code principal=acme}; one per key, sorted by key
 */
public record JournalLine(AccountId accountId, BigDecimal amount, Side side, ForeignAmount foreign, List<Tag> tags) {

    public JournalLine {
        Objects.requireNonNull(accountId, "accountId");
        Objects.requireNonNull(amount, "amount");
        Objects.requireNonNull(side, "side");
        if (amount.signum() <= 0) {
            throw new IllegalArgumentException("Amount must be positive: " + amount);
        }
        tags = Tag.merge(List.of(), tags == null ? List.of() : tags);
    }

    /** A line without tags. */
    public JournalLine(AccountId accountId, BigDecimal amount, Side side, ForeignAmount foreign) {
        this(accountId, amount, side, foreign, List.of());
    }

    /** This line with {@code added} tags, replacing any of its tags with the same key. */
    public JournalLine withTags(Collection<Tag> added) {
        return new JournalLine(accountId, amount, side, foreign, Tag.merge(tags, added));
    }

    /** This line with {@code defaults} for the keys it has no tag for yet. */
    public JournalLine withDefaultTags(Collection<Tag> defaults) {
        return new JournalLine(accountId, amount, side, foreign, Tag.merge(defaults, tags));
    }

    /** The value of the line's tag with this key, if it has one. */
    public Optional<String> tag(String key) {
        return tags.stream().filter(t -> t.key().equals(key)).map(Tag::value).findFirst();
    }

    /** A base-currency debit. */
    public static JournalLine debit(AccountId accountId, BigDecimal amount) {
        return new JournalLine(accountId, amount, Side.DEBIT, null);
    }

    /** A base-currency credit. */
    public static JournalLine credit(AccountId accountId, BigDecimal amount) {
        return new JournalLine(accountId, amount, Side.CREDIT, null);
    }

    /** The amount in the account's own currency, if it is not the base currency. */
    public Optional<ForeignAmount> foreignAmount() {
        return Optional.ofNullable(foreign);
    }
}
