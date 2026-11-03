package io.joshuasalcedo.accounting.domain;

import java.util.List;

/**
 * Sends events of one kind to the outside world. Core only defines this; the application
 * supplies the implementation (in-memory, Spring, NATS, ...).
 *
 * <p>Each package extends this with one method per event, and routes {@link #publish} to them.
 */
public interface EventPublisher<E extends DomainEvent> {

    void publish(E event);

    default void publishAll(List<? extends E> events) {
        events.forEach(this::publish);
    }
}
