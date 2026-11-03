package io.joshuasalcedo.accounting.domain.bank.rule;

import java.math.BigDecimal;
import java.util.Objects;

/**
 * Decides which suggestions are accepted without a person reviewing them: only when the policy is
 * on, the suggestion's source allows it (a rule marked {@code autoAdd}, for instance) and its
 * confidence is at least {@code minimumConfidence}. Everything else waits for review.
 *
 * @param enabled           false to send every suggestion to review
 * @param minimumConfidence from 0 to 1, e.g. 0.95 so that only near-certain AI suggestions pass
 */
public record AutoAcceptPolicy(boolean enabled, BigDecimal minimumConfidence) {

    /** Never accepts anything on its own: every suggestion waits for review. */
    public static final AutoAcceptPolicy NEVER = new AutoAcceptPolicy(false, BigDecimal.ONE);

    public AutoAcceptPolicy {
        Objects.requireNonNull(minimumConfidence, "minimumConfidence");
        if (minimumConfidence.signum() < 0 || minimumConfidence.compareTo(BigDecimal.ONE) > 0) {
            throw new IllegalArgumentException("Minimum confidence must be from 0 to 1: " + minimumConfidence);
        }
    }

    /** Accepts suggestions that allow it with at least this confidence, e.g. "0.95". */
    public static AutoAcceptPolicy atLeast(String minimumConfidence) {
        return new AutoAcceptPolicy(true, new BigDecimal(minimumConfidence));
    }

    public boolean accepts(Suggestion suggestion) {
        Objects.requireNonNull(suggestion, "suggestion");
        return enabled && suggestion.autoAccept() && suggestion.confidence().compareTo(minimumConfidence) >= 0;
    }
}
