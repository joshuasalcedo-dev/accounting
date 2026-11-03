package io.joshuasalcedo.accounting.domain.bank;

import io.joshuasalcedo.accounting.domain.EventPublisher;

/** Implement one method per bank account event; {@link #publish} routes each event to it. */
public interface BankAccountEventPublisher extends EventPublisher<BankAccountEvent> {

    void bankAccountCreated(BankAccountEvent.BankAccountCreated event);

    void bankAccountUpdated(BankAccountEvent.BankAccountUpdated event);

    @Override
    default void publish(BankAccountEvent event) {
        switch (event) {
            case BankAccountEvent.BankAccountCreated e -> bankAccountCreated(e);
            case BankAccountEvent.BankAccountUpdated e -> bankAccountUpdated(e);
        }
    }
}
