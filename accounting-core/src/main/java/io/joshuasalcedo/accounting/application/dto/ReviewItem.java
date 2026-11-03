package io.joshuasalcedo.accounting.application.dto;

import io.joshuasalcedo.accounting.domain.bank.entity.BankTransaction;
import io.joshuasalcedo.accounting.domain.bank.rule.Suggestion;

import java.util.Objects;
import java.util.Optional;

/**
 * One bank transaction waiting for review, with what the rules suggest for it, if anything.
 *
 * @param suggestion the first matching rule's suggestion; empty if no rule matches
 */
public record ReviewItem(BankTransaction transaction, Optional<Suggestion> suggestion) {

    public ReviewItem {
        Objects.requireNonNull(transaction, "transaction");
        Objects.requireNonNull(suggestion, "suggestion");
    }
}
