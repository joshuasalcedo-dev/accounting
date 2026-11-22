package io.joshuasalcedo.accounting.spring;

import io.joshuasalcedo.accounting.domain.DomainEvent;
import io.joshuasalcedo.accounting.domain.TenantId;

/**
 * An event of one tenant's books, as a Spring application event (with {@code accounting.tenancy=schema}): whose books
 * changed, and what happened. Sent after the change commits.
 * <pre>{@code
 * @EventListener
 * void on(AccountingTenantEvent e) {
 *     if (e.event() instanceof JournalEvent.EntryPosted posted) { ... e.tenant() ... }
 * }
 * }</pre>
 */
public record AccountingTenantEvent(TenantId tenant, DomainEvent event) {
}
