package io.joshuasalcedo.accounting.domain.liability.bill;

import io.joshuasalcedo.accounting.domain.DomainIds;

import java.util.Objects;
import java.util.UUID;

/** A bill's id. */
public record BillId(UUID value) {
    public BillId {
        Objects.requireNonNull(value, "value");
    }

    public static BillId newId() {
        return new BillId(DomainIds.next());
    }
}
