package io.joshuasalcedo.accounting.domain;

/**
 * Something was created. Lets a listener handle "anything created" (an audit log, a search index)
 * without knowing each event.
 *
 * @param <ID> the id of what was created
 * @param <S>  an unchangeable snapshot of it at the moment it was created, never the live object
 */
public interface CreatedEvent<ID, S> extends DomainEvent {

    ID id();

    S snapshot();
}
