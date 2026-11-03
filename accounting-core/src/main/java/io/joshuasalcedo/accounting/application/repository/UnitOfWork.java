package io.joshuasalcedo.accounting.application.repository;

/**
 * Port for running one use case as one database transaction: everything it saves is kept, or
 * none of it is. The application supplies it, e.g. with Spring's {@code TransactionTemplate} or a
 * JDBC connection's commit and rollback.
 */
@FunctionalInterface
public interface UnitOfWork {

    /** Runs {@code work} in a transaction; commits if it returns, rolls back if it throws. */
    void inTransaction(Runnable work);

    /**
     * Runs {@code action} once the current transaction has committed, or now if none is running.
     * The library publishes events and posts to the audit this way, so nothing is announced that
     * was rolled back. When the application runs the transactions (e.g. a library call inside the
     * application's own {@code @Transactional}), override this to wait for its commit, e.g. with
     * Spring's {@code TransactionSynchronization.afterCommit}; the default runs at once, which is
     * right only when {@link #inTransaction} itself commits.
     */
    default void afterCommit(Runnable action) {
        action.run();
    }

    /** No transaction at all, for in-memory repositories and tests. */
    static UnitOfWork none() {
        return Runnable::run;
    }
}
