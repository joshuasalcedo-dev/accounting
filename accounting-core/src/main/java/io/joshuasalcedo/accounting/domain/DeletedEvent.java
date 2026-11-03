package io.joshuasalcedo.accounting.domain;

/**
 * Something was deleted.
 *
 * @param <ID> the id of what was deleted
 */
public interface DeletedEvent<ID> extends DomainEvent {

    ID id();
}
