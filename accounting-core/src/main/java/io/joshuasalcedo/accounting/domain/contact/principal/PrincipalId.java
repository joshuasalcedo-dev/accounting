package io.joshuasalcedo.accounting.domain.contact.principal;

import io.joshuasalcedo.accounting.domain.DomainIds;

import java.util.Objects;
import java.util.UUID;

/** A principal's id: someone the business sells for, on commission. */
public record PrincipalId(UUID value) {
    public PrincipalId {
        Objects.requireNonNull(value, "value");
    }

    public static PrincipalId newId() {
        return new PrincipalId(DomainIds.next());
    }
}
