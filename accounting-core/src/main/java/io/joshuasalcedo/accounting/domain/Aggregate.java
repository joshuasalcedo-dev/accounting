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
 *
 * <p>Two aggregates are equal when they are the same kind with the same id, even if they are two
 * loaded copies.
 *
 * <p>The {@link #version} is for storage: a new aggregate starts at 0 and a restored one keeps
 * the version it was stored with. A repository should refuse to save over a newer stored version,
 * so two people editing the same thing do not silently overwrite each other.
 */
public abstract class Aggregate<ID, E extends DomainEvent> {

    private final ID id;
    private final List<E> events = new ArrayList<>();
    private long version;

    protected Aggregate(ID id) {
        this.id = Objects.requireNonNull(id, "id");
    }

    public final ID id() {
        return id;
    }

    /** The stored version this aggregate was loaded at; 0 if it was never stored. */
    public final long version() {
        return version;
    }

    /** Sets the version when rebuilding a stored aggregate. Only for {@code restore} methods. */
    protected final void restoreVersion(long version) {
        if (version < 0) {
            throw new IllegalArgumentException("Version must not be negative: " + version);
        }
        this.version = version;
    }

    protected final void recordEvent(E event) {
        events.add(Objects.requireNonNull(event, "event"));
    }

    /** Returns the recorded events and clears them. */
    public final List<E> pullEvents() {
        List<E> pulled = List.copyOf(events);
        events.clear();
        return pulled;
    }

    @Override
    public final boolean equals(Object o) {
        if (this == o) return true;
        return o != null && o.getClass() == getClass() && id.equals(((Aggregate<?, ?>) o).id);
    }

    @Override
    public final int hashCode() {
        return Objects.hash(getClass(), id);
    }
}
