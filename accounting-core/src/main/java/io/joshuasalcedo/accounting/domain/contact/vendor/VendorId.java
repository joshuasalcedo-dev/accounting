package io.joshuasalcedo.accounting.domain.contact.vendor;

import io.joshuasalcedo.accounting.domain.DomainIds;

import java.util.Objects;
import java.util.UUID;

/** A vendor's id. */
public record VendorId(UUID value) {
    public VendorId {
        Objects.requireNonNull(value, "value");
    }

    public static VendorId newId() {
        return new VendorId(DomainIds.next());
    }
}
