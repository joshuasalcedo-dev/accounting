package io.joshuasalcedo.accounting.domain.core.journal;

import io.joshuasalcedo.accounting.domain.Side;
import io.joshuasalcedo.accounting.domain.core.Tag;
import io.joshuasalcedo.accounting.domain.core.account.AccountId;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * What a business document asks the books to record: a bill's expenses owed to its vendor, an invoice's sales owed by
 * its customer, a payment. Balanced debits and credits in the books' currency, under a {@code key} that is the
 * document's own (so recording it again books nothing), with the document's number as its reference.
 *
 * @param key         unique in the books for what caused it, e.g. {@code bill-<id>}
 * @param reference   the document's number, to show and search by: unique among the books' live entries, so only
 *                    a document the business numbers itself (an invoice) gives one; null when none
 * @param tags        tags for every line, e.g. {@code vendor=<id>}
 */
public record Posting(String key, LocalDate date, String description, String reference, List<Line> lines, List<Tag> tags) {

    /** One line: an amount on one side of one account, in the books' currency. */
    public record Line(AccountId account, Side side, BigDecimal amount) {
        public Line {
            Objects.requireNonNull(account, "account");
            Objects.requireNonNull(side, "side");
            Objects.requireNonNull(amount, "amount");
            if (amount.signum() <= 0) {
                throw new IllegalArgumentException("A posting line's amount must be positive: " + amount);
            }
        }

        public static Line debit(AccountId account, BigDecimal amount) {
            return new Line(account, Side.DEBIT, amount);
        }

        public static Line credit(AccountId account, BigDecimal amount) {
            return new Line(account, Side.CREDIT, amount);
        }
    }

    public Posting {
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(date, "date");
        Objects.requireNonNull(description, "description");
        key = key.strip();
        if (key.isEmpty()) {
            throw new IllegalArgumentException("A posting needs its key");
        }
        lines = merged(Objects.requireNonNull(lines, "lines"));
        if (lines.size() < 2) {
            throw new IllegalArgumentException("A posting needs at least 2 lines");
        }
        BigDecimal debits = total(lines, Side.DEBIT);
        BigDecimal credits = total(lines, Side.CREDIT);
        if (debits.compareTo(credits) != 0) {
            throw new IllegalArgumentException("A posting must balance: debits " + debits + ", credits " + credits);
        }
        tags = List.copyOf(tags == null ? List.of() : tags);
        reference = reference == null || reference.isBlank() ? null : reference.strip();
    }

    /** The debits (or credits) in all. */
    public BigDecimal total(Side side) {
        return total(lines, side);
    }

    private static BigDecimal total(List<Line> lines, Side side) {
        return lines.stream().filter(l -> l.side() == side).map(Line::amount).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    /** Lines on the same account and side are one line, in the order first given. */
    private static List<Line> merged(List<Line> lines) {
        Map<String, Line> byAccountAndSide = new LinkedHashMap<>();
        for (Line l : lines) {
            byAccountAndSide.merge(l.account().value() + "|" + l.side(), l,
                                   (a, b) -> new Line(a.account(), a.side(), a.amount().add(b.amount())));
        }
        return List.copyOf(new ArrayList<>(byAccountAndSide.values()));
    }
}
