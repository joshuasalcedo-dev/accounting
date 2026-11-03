package io.joshuasalcedo.accounting.domain.bank.review;

import io.joshuasalcedo.accounting.domain.bank.entity.BankTransaction;
import io.joshuasalcedo.accounting.domain.bank.rule.Suggestion;
import java.util.Optional;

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
