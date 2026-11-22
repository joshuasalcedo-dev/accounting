package io.joshuasalcedo.accounting.domain.catalog;

import io.joshuasalcedo.accounting.domain.CreatedEvent;
import io.joshuasalcedo.accounting.domain.DomainEvent;
import io.joshuasalcedo.accounting.domain.UpdatedEvent;
import io.joshuasalcedo.accounting.domain.core.account.ChartOfAccountsId;

import java.time.Instant;

/** Events about the catalog's products. */
public sealed interface ProductEvent extends DomainEvent {
    ProductId id();

    ChartOfAccountsId chartId();

    record ProductCreated(ProductId id, ChartOfAccountsId chartId, Product.Snapshot snapshot, Instant occurredAt)
            implements ProductEvent, CreatedEvent<ProductId, Product.Snapshot> {
    }

    /** Its name, price, accounts, recipe or suppliers changed. */
    record ProductChanged(ProductId id, ChartOfAccountsId chartId, Product.Snapshot snapshot, Instant occurredAt)
            implements ProductEvent, UpdatedEvent<ProductId, Product.Snapshot> {
    }

    /** It is no longer sold or bought. */
    record ProductDiscontinued(ProductId id, ChartOfAccountsId chartId, Instant occurredAt) implements ProductEvent {
    }
}
