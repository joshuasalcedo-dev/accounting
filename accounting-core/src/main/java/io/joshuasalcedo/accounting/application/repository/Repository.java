package io.joshuasalcedo.accounting.application.repository;

import java.util.Optional;

/**
 * Port for storing aggregates. The application layer uses it to load and save; an adapter
 * supplies the implementation (JPA, JDBC, in-memory, ...).
 *
 * <p>Each package extends this with the exact lookups it needs.
 */
public interface Repository<A, ID> {

    void save(A aggregate);

    Optional<A> findById(ID id);
}
