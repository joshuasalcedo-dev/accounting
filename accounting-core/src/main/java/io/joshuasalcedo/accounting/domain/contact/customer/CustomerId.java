package io.joshuasalcedo.accounting.domain.contact.customer;

import io.joshuasalcedo.accounting.domain.DomainIds;

import java.util.Objects;
import java.util.UUID;

/** A customer's id. */
public record CustomerId(UUID value) {
    public CustomerId {
        Objects.requireNonNull(value, "value");
    }

    public static CustomerId newId() {
        return new CustomerId(DomainIds.next());
    }
}
