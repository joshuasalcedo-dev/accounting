package io.joshuasalcedo.accounting.domain.core.ledger;

import io.joshuasalcedo.accounting.domain.core.Tag;
import io.joshuasalcedo.accounting.domain.core.journal.JournalEntry;
import io.joshuasalcedo.accounting.domain.core.journal.JournalLine;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * A {@link DailyTotal} of only the lines carrying one tag: what was posted to an account on a day
 * for, say, {@code principal=acme}. A line with two tags counts once under each. Built into
 * {@link Balances}, the totals of one tag give that tag's balances and reports, e.g. an income
 * statement for one principal.
 */
public record TaggedTotal(Tag tag, DailyTotal total) {

    public TaggedTotal {
        Objects.requireNonNull(tag, "tag");
        Objects.requireNonNull(total, "total");
    }

    /** What one posted entry adds, per tag and account. */
    public static List<TaggedTotal> of(JournalEntry entry) {
        Map<String, TaggedTotal> byKey = new LinkedHashMap<>();
        for (JournalLine line : entry.lines()) {
            DailyTotal one = DailyTotal.ofLine(line.accountId(), entry.date(), line.side(), line.amount(), line.foreign(),
                    entry.isClosing());
            for (Tag tag : line.tags()) {
                byKey.merge(key(tag, one), new TaggedTotal(tag, one), TaggedTotal::plus);
            }
        }
        return List.copyOf(byKey.values());
    }

    /** The tagged totals of {@code postings}. */
    public static List<TaggedTotal> of(Collection<LedgerPosting> postings) {
        Map<String, TaggedTotal> byKey = new LinkedHashMap<>();
        for (LedgerPosting p : postings) {
            DailyTotal one = DailyTotal.ofLine(p.accountId(), p.date(), p.side(), p.amount(), p.foreign(), p.isClosing());
            for (Tag tag : p.tags()) {
                byKey.merge(key(tag, one), new TaggedTotal(tag, one), TaggedTotal::plus);
            }
        }
        return sorted(byKey.values());
    }

    /** Adds up totals of the same tag, account and day. */
    public static List<TaggedTotal> combine(Collection<TaggedTotal> totals) {
        Map<String, TaggedTotal> byKey = new LinkedHashMap<>();
        for (TaggedTotal t : totals) {
            byKey.merge(key(t.tag(), t.total()), t, TaggedTotal::plus);
        }
        return sorted(byKey.values());
    }

    public TaggedTotal plus(TaggedTotal other) {
        if (!tag.equals(other.tag)) {
            throw new IllegalArgumentException("Only totals of the same tag add up");
        }
        return new TaggedTotal(tag, total.plus(other.total));
    }

    /** Whether two tagged totals are the same amounts, whatever their scale. */
    public boolean sameAs(TaggedTotal other) {
        return tag.equals(other.tag) && total.sameAs(other.total);
    }

    static String key(Tag tag, DailyTotal total) {
        return tag + "|" + total.accountId().value() + "|" + total.date();
    }

    private static List<TaggedTotal> sorted(Collection<TaggedTotal> totals) {
        List<TaggedTotal> list = new ArrayList<>(totals);
        list.sort(Comparator.comparing((TaggedTotal t) -> t.total().date()).thenComparing(t -> t.tag().toString())
                .thenComparing(t -> t.total().accountId().value()));
        return List.copyOf(list);
    }
}
