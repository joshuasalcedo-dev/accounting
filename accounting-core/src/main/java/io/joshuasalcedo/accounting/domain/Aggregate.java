package io.joshuasalcedo.accounting.domain;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Base for the objects that change state and raise events.
 *
 * <p>An aggregate only records its events. The caller saves the aggregate first, then takes
 * the events with {@link #pullEvents} and publishes them, so nothing is announced that was
 * never saved.
 */
public abstract class Aggregate<ID, E extends DomainEvent> {

    private final ID id;
    private final List<E> events = new ArrayList<>();

    protected Aggregate(ID id) {
        this.id = Objects.requireNonNull(id, "id");
    }

    public ID id() {
        return id;
    }

    protected void recordEvent(E event) {
        events.add(Objects.requireNonNull(event, "event"));
    }

    /** Returns the recorded events and clears them. */
    public List<E> pullEvents() {
        List<E> pulled = List.copyOf(events);
        events.clear();
        return pulled;
    }
}
