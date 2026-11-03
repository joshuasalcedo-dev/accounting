package io.joshuasalcedo.accounting.domain.core;

import io.joshuasalcedo.accounting.domain.DomainIds;
import java.util.Objects;
import java.util.UUID;

public record TransactionId(UUID value) {
    public TransactionId {
        Objects.requireNonNull(value, "value");
    }

    public static TransactionId newId() {
        return new TransactionId(DomainIds.next());
    }
}
