package io.joshuasalcedo.accounting.application.repository;

import io.joshuasalcedo.accounting.application.dto.AuditRecord;

/**
 * Where to send every committed change for an audit trail: a file, a log service, another
 * database. Each change arrives as one {@link AuditRecord}: who made it, what it was, when, and its
 * events.
 *
 * <p>The library never waits for it. After a change commits, its record is handed to
 * {@link #post} on a background thread, one change at a time in commit order, and the change's
 * caller has already moved on. If {@code post} throws, it is logged and the books are not
 * affected. Because nothing waits, records still queued are lost if the application stops
 * abruptly; use a durable sink if every one must be kept.
 */
@FunctionalInterface
public interface AuditSink {

    /** The logger {@link #log()} writes to. */
    String LOGGER = "io.joshuasalcedo.accounting.audit";

    /** One committed change. Should be quick; it runs on the audit thread. */
    void post(AuditRecord record);

    /** Sends nothing anywhere. */
    static AuditSink none() {
        return record -> { };
    }

    /**
     * The default: writes every change at DEBUG to the logger {@value #LOGGER}, so it costs nothing
     * until that logger is turned to DEBUG.
     */
    static AuditSink log() {
        System.Logger log = System.getLogger(LOGGER);
        return record -> {
            if (log.isLoggable(System.Logger.Level.DEBUG)) {
                record.events().forEach(event -> log.log(System.Logger.Level.DEBUG, "{0} by {1}: {2}",
                        record.useCase(), record.actor(), event));
            }
        };
    }
}
