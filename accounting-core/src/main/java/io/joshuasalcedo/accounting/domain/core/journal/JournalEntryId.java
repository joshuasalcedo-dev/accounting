package io.joshuasalcedo.accounting.domain.core.journal;

import io.joshuasalcedo.accounting.domain.DomainIds;
import java.util.Objects;
import java.util.UUID;

public record JournalEntryId(UUID value) {
    public JournalEntryId {
        Objects.requireNonNull(value, "value");
    }

    public static JournalEntryId newId() {
        return new JournalEntryId(DomainIds.next());
    }
}
