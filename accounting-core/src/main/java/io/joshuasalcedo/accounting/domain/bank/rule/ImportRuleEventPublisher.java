package io.joshuasalcedo.accounting.domain.bank.rule;

import io.joshuasalcedo.accounting.domain.EventPublisher;

/** Implement one method per import rule event; {@link #publish} routes each event to it. */
public interface ImportRuleEventPublisher extends EventPublisher<ImportRuleEvent> {

    void ruleCreated(ImportRuleEvent.ImportRuleCreated event);

    void ruleUpdated(ImportRuleEvent.ImportRuleUpdated event);

    @Override
    default void publish(ImportRuleEvent event) {
        switch (event) {
            case ImportRuleEvent.ImportRuleCreated e -> ruleCreated(e);
            case ImportRuleEvent.ImportRuleUpdated e -> ruleUpdated(e);
        }
    }
}
