package io.joshuasalcedo.accounting.domain.bank;

import io.joshuasalcedo.accounting.domain.EventPublisher;

/** Implement one method per bank transaction event; {@link #publish} routes each event to it. */
public interface BankTransactionEventPublisher extends EventPublisher<BankTransactionEvent> {

    void imported(BankTransactionEvent.BankTransactionImported event);

    void added(BankTransactionEvent.BankTransactionAdded event);

    void matched(BankTransactionEvent.BankTransactionMatched event);

    void excluded(BankTransactionEvent.BankTransactionExcluded event);

    void reopened(BankTransactionEvent.BankTransactionReopened event);

    @Override
    default void publish(BankTransactionEvent event) {
        switch (event) {
            case BankTransactionEvent.BankTransactionImported e -> imported(e);
            case BankTransactionEvent.BankTransactionAdded e -> added(e);
            case BankTransactionEvent.BankTransactionMatched e -> matched(e);
            case BankTransactionEvent.BankTransactionExcluded e -> excluded(e);
            case BankTransactionEvent.BankTransactionReopened e -> reopened(e);
        }
    }
}
