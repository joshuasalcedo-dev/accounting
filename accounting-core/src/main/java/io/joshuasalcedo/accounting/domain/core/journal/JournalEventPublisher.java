package io.joshuasalcedo.accounting.domain.core.journal;

import io.joshuasalcedo.accounting.domain.EventPublisher;

/** Implement one method per journal event; {@link #publish} routes each event to it. */
public interface JournalEventPublisher extends EventPublisher<JournalEvent> {

    void entryPosted(JournalEvent.EntryPosted event);

    void entryVoided(JournalEvent.EntryVoided event);

    @Override
    default void publish(JournalEvent event) {
        switch (event) {
            case JournalEvent.EntryPosted e -> entryPosted(e);
            case JournalEvent.EntryVoided e -> entryVoided(e);
        }
    }
}
