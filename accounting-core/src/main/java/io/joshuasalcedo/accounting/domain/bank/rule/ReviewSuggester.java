package io.joshuasalcedo.accounting.domain.bank.rule;

import io.joshuasalcedo.accounting.domain.bank.service.ImportRuleEngine;
import io.joshuasalcedo.accounting.domain.bank.entity.BankTransaction;

import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Port: proposes how to review a bank transaction. Import rules are one source
 * ({@code ImportRuleEngine#suggester}); an AI bookkeeper can be another, supplied from outside
 * the domain.
 */
@FunctionalInterface
public interface ReviewSuggester {

    /** A suggestion for {@code transaction}, or empty if this source has none. */
    Optional<Suggestion> suggest(BankTransaction transaction);

    /** Asks each suggester in turn and takes the first suggestion, e.g. rules first, then AI. */
    static ReviewSuggester firstOf(ReviewSuggester... suggesters) {
        List<ReviewSuggester> all = Arrays.asList(suggesters);
        all.forEach(s -> Objects.requireNonNull(s, "suggester"));
        return transaction -> all.stream()
                .map(s -> s.suggest(transaction))
                .flatMap(Optional::stream)
                .findFirst();
    }
}
