package io.joshuasalcedo.accounting.domain;

import java.time.Instant;

/** Something that happened in the books. */
public interface DomainEvent {
    Instant occurredAt();
}
