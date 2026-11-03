package io.joshuasalcedo.accounting.domain;

import java.util.Optional;

/**
 * Port for storing aggregates. Core only defines it; the application supplies the
 * implementation (JPA, JDBC, in-memory, ...).
 *
 * <p>Each package extends this with the exact lookups it needs.
 */
public interface Repository<A, ID> {

    void save(A aggregate);

    Optional<A> findById(ID id);
}
