package io.joshuasalcedo.accounting.domain;

import java.util.List;

/**
 * Sends domain events to the outside world. Core only defines this port; the application
 * supplies the implementation (in-memory, Spring, NATS, ...) and decides how to route each event.
 */
@FunctionalInterface
public interface EventPublisher {

    void publish(DomainEvent event);

    default void publishAll(List<? extends DomainEvent> events) {
        events.forEach(this::publish);
    }
}
