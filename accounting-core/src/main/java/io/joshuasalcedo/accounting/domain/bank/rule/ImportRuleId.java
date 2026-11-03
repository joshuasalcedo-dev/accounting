package io.joshuasalcedo.accounting.domain.bank.rule;

import java.util.Objects;
import java.util.UUID;

/** Identifies an import rule. */
public record ImportRuleId(UUID value) {

    public ImportRuleId {
        Objects.requireNonNull(value, "value");
    }

    public static ImportRuleId newId() {
        return new ImportRuleId(UUID.randomUUID());
    }
}
