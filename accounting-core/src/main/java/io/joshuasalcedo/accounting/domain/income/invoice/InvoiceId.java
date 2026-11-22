package io.joshuasalcedo.accounting.domain.income.invoice;

import io.joshuasalcedo.accounting.domain.DomainIds;

import java.util.Objects;
import java.util.UUID;

/** An invoice's id. */
public record InvoiceId(UUID value) {
    public InvoiceId {
        Objects.requireNonNull(value, "value");
    }

    public static InvoiceId newId() {
        return new InvoiceId(DomainIds.next());
    }
}
