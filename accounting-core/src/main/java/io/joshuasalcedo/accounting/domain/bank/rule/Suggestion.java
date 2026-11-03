package io.joshuasalcedo.accounting.domain.bank.rule;

import io.joshuasalcedo.accounting.domain.bank.entity.BankTransaction;
import io.joshuasalcedo.accounting.domain.bank.entity.BankTransactionId;

import java.math.BigDecimal;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * A proposal for how to review one bank transaction. It changes nothing by itself: it is accepted
 * by a person, or automatically when {@link AutoAcceptPolicy} allows, and then goes through the
 * same checks as any review.
 *
 * @param transactionId the bank transaction it is for
 * @param kind          add it to the books, or exclude it
 * @param template      for ADD: how to book it; null for EXCLUDE
 * @param lines         for ADD: the template applied to the transaction, with sides and amounts;
 *                      empty for EXCLUDE
 * @param excludeReason for EXCLUDE: why; null for ADD
 * @param source        who suggested it
 * @param sourceId      which rule, model or past transaction; free text, for showing a person
 * @param confidence    from 0 to 1; a rule is 1
 * @param autoAccept    whether the source says it may be accepted without review
 */
public record Suggestion(BankTransactionId transactionId, Kind kind, EntryTemplate template,
                         List<EntryTemplate.PlannedLine> lines, String excludeReason, Source source,
                         String sourceId, BigDecimal confidence, boolean autoAccept) {

    public enum Kind { ADD, EXCLUDE }

    /** Where a suggestion came from. */
    public enum Source {
        /** An import rule. */
        RULE,
        /** An AI model. */
        AI,
        /** How similar transactions were reviewed before. */
        HISTORY
    }

    public Suggestion {
        Objects.requireNonNull(transactionId, "transactionId");
        Objects.requireNonNull(kind, "kind");
        lines = List.copyOf(Objects.requireNonNull(lines, "lines"));
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(sourceId, "sourceId");
        Objects.requireNonNull(confidence, "confidence");
        if (confidence.signum() < 0 || confidence.compareTo(BigDecimal.ONE) > 0) {
            throw new IllegalArgumentException("Confidence must be from 0 to 1: " + confidence);
        }
        if (kind == Kind.ADD && (template == null || lines.isEmpty())) {
            throw new IllegalArgumentException("A suggestion to add needs a template and its lines");
        }
        if (kind == Kind.EXCLUDE && (excludeReason == null || excludeReason.isBlank() || template != null || !lines.isEmpty())) {
            throw new IllegalArgumentException("A suggestion to exclude needs a reason and no template");
        }
    }

    /** A suggestion to book {@code transaction} with {@code template}. */
    public static Suggestion add(BankTransaction transaction, EntryTemplate template, Source source, String sourceId,
                                 BigDecimal confidence, boolean autoAccept) {
        Objects.requireNonNull(transaction, "transaction");
        Objects.requireNonNull(template, "template");
        return new Suggestion(transaction.id(), Kind.ADD, template, template.linesFor(transaction), null,
                source, sourceId, confidence, autoAccept);
    }

    /** A suggestion to leave {@code transaction} out of the books. */
    public static Suggestion exclude(BankTransaction transaction, String reason, Source source, String sourceId,
                                     BigDecimal confidence, boolean autoAccept) {
        Objects.requireNonNull(transaction, "transaction");
        return new Suggestion(transaction.id(), Kind.EXCLUDE, null, List.of(), reason, source, sourceId,
                confidence, autoAccept);
    }

    public Optional<EntryTemplate> templateIfAny() {
        return Optional.ofNullable(template);
    }

    /** The total of the lines. */
    public BigDecimal total() {
        return lines.stream().map(EntryTemplate.PlannedLine::amount).reduce(BigDecimal.ZERO, BigDecimal::add);
    }
}
