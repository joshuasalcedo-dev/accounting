package io.joshuasalcedo.accounting.domain;

/**
 * Something changed.
 *
 * @param <ID> the id of what changed
 * @param <S>  an unchangeable snapshot of it after the change, never the live object
 */
public interface UpdatedEvent<ID, S> extends DomainEvent {

    ID id();

    S snapshot();
}
