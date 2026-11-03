package io.joshuasalcedo.accounting.domain.core.account;

import io.joshuasalcedo.accounting.domain.core.money.Currency;
import io.joshuasalcedo.accounting.domain.DomainEvent;

import java.time.Instant;
import java.time.LocalDate;

/** Changes to a chart: its accounts and its enabled currencies. */
public sealed interface ChartOfAccountsEvent extends DomainEvent {

    ChartOfAccountsId chartId();

    /** {@code parentId} is null for a top-level account. */
    record AccountAdded(ChartOfAccountsId chartId, AccountId accountId, AccountCategory category,
                        String name, Currency currency, AccountId parentId,
                        Instant occurredAt) implements ChartOfAccountsEvent {
    }

    record AccountRemoved(ChartOfAccountsId chartId, AccountId accountId,
                          Instant occurredAt) implements ChartOfAccountsEvent {
    }

    record AccountRenamed(ChartOfAccountsId chartId, AccountId accountId, String oldName, String newName,
                          Instant occurredAt) implements ChartOfAccountsEvent {
    }

    /** The account takes no new postings. */
    record AccountDeactivated(ChartOfAccountsId chartId, AccountId accountId,
                              Instant occurredAt) implements ChartOfAccountsEvent {
    }

    record AccountReactivated(ChartOfAccountsId chartId, AccountId accountId,
                              Instant occurredAt) implements ChartOfAccountsEvent {
    }

    /** Accounts may now use {@code currency}. */
    record CurrencyEnabled(ChartOfAccountsId chartId, Currency currency,
                           Instant occurredAt) implements ChartOfAccountsEvent {
    }

    /** Accounts may no longer use {@code currency}. */
    record CurrencyDisabled(ChartOfAccountsId chartId, Currency currency,
                            Instant occurredAt) implements ChartOfAccountsEvent {
    }

    /** No entry dated on or before {@code closedThrough} can be posted any more. */
    record BooksClosed(ChartOfAccountsId chartId, LocalDate closedThrough,
                       Instant occurredAt) implements ChartOfAccountsEvent {
    }

    /** Closed periods were reopened; {@code closedThrough} is the new date, or null if all are open. */
    record BooksReopened(ChartOfAccountsId chartId, LocalDate closedThrough,
                         Instant occurredAt) implements ChartOfAccountsEvent {
    }
}
