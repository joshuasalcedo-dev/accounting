package io.joshuasalcedo.accounting.application.dto;

import io.joshuasalcedo.accounting.domain.DomainEvent;

import java.time.Instant;
import java.util.List;
import java.util.Objects;

/**
 * One committed change, for an audit trail: who made it, what it was, when, and the events it
 * raised (each carrying the full detail, e.g. an entry's lines).
 *
 * @param actor   who made the change, as given to {@code AccountingService.actingAs}; "system" if nobody was given
 * @param useCase what was done, e.g. "post entry", "add bank transaction"
 * @param at      when it was committed
 */
public record AuditRecord(String actor, String useCase, Instant at, List<DomainEvent> events) {

    public AuditRecord {
        Objects.requireNonNull(actor, "actor");
        Objects.requireNonNull(useCase, "useCase");
        Objects.requireNonNull(at, "at");
        events = List.copyOf(events);
    }
}
