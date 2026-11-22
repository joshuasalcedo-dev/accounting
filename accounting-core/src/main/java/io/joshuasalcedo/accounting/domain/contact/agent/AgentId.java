package io.joshuasalcedo.accounting.domain.contact.agent;

import io.joshuasalcedo.accounting.domain.DomainIds;

import java.util.Objects;
import java.util.UUID;

/** A sales agent's id. */
public record AgentId(UUID value) {
    public AgentId {
        Objects.requireNonNull(value, "value");
    }

    public static AgentId newId() {
        return new AgentId(DomainIds.next());
    }
}
