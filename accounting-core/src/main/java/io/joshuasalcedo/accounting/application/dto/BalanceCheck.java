package io.joshuasalcedo.accounting.application.dto;

import java.util.List;

/**
 * The result of checking the balance store against the journal entries it is derived from.
 *
 * @param checked     how many account-days were compared
 * @param differences each account and day where the store and the entries disagree; empty when correct
 */
public record BalanceCheck(int checked, List<String> differences) {

    public BalanceCheck {
        differences = List.copyOf(differences);
    }

    public boolean isCorrect() {
        return differences.isEmpty();
    }
}
