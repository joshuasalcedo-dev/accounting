package io.joshuasalcedo.accounting.domain.bank.rule;

import io.joshuasalcedo.accounting.domain.CreatedEvent;
import io.joshuasalcedo.accounting.domain.DeletedEvent;
import io.joshuasalcedo.accounting.domain.DomainEvent;
import io.joshuasalcedo.accounting.domain.UpdatedEvent;
import io.joshuasalcedo.accounting.domain.core.account.ChartOfAccountsId;

import java.time.Instant;

/** Events about import rules. */
public sealed interface ImportRuleEvent extends DomainEvent {

    ImportRuleId id();

    ChartOfAccountsId chartId();

    record ImportRuleCreated(ImportRuleId id, ChartOfAccountsId chartId, ImportRule.Snapshot snapshot,
                             Instant occurredAt)
            implements ImportRuleEvent, CreatedEvent<ImportRuleId, ImportRule.Snapshot> {
    }

    /** The rule changed: its definition, priority, or whether it is enabled. */
    record ImportRuleUpdated(ImportRuleId id, ChartOfAccountsId chartId, ImportRule.Snapshot snapshot,
                             Instant occurredAt)
            implements ImportRuleEvent, UpdatedEvent<ImportRuleId, ImportRule.Snapshot> {
    }

    /** The rule was deleted; {@code snapshot} is what it was. */
    record ImportRuleDeleted(ImportRuleId id, ChartOfAccountsId chartId, ImportRule.Snapshot snapshot,
                             Instant occurredAt)
            implements ImportRuleEvent, DeletedEvent<ImportRuleId> {
    }
}
