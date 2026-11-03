package io.joshuasalcedo.accounting.domain.bank.reconciliation;

import io.joshuasalcedo.accounting.domain.DomainIds;
import java.util.Objects;
import java.util.UUID;

/** Identifies a reconciliation. */
public record ReconciliationId(UUID value) {

    public ReconciliationId {
        Objects.requireNonNull(value, "value");
    }

    public static ReconciliationId newId() {
        return new ReconciliationId(DomainIds.next());
    }
}
