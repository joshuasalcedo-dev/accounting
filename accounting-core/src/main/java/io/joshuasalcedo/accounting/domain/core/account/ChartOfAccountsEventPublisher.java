package io.joshuasalcedo.accounting.domain.core.account;

import io.joshuasalcedo.accounting.domain.EventPublisher;

/** Implement one method per event; {@link #publish} routes each event to it. */
public interface ChartOfAccountsEventPublisher extends EventPublisher<ChartOfAccountsEvent> {

    void accountAdded(ChartOfAccountsEvent.AccountAdded event);

    void accountRemoved(ChartOfAccountsEvent.AccountRemoved event);

    void accountRenamed(ChartOfAccountsEvent.AccountRenamed event);

    void accountDeactivated(ChartOfAccountsEvent.AccountDeactivated event);

    void accountReactivated(ChartOfAccountsEvent.AccountReactivated event);

    void currencyEnabled(ChartOfAccountsEvent.CurrencyEnabled event);

    void currencyDisabled(ChartOfAccountsEvent.CurrencyDisabled event);

    void booksClosed(ChartOfAccountsEvent.BooksClosed event);

    void booksReopened(ChartOfAccountsEvent.BooksReopened event);

    @Override
    default void publish(ChartOfAccountsEvent event) {
        switch (event) {
            case ChartOfAccountsEvent.AccountAdded e -> accountAdded(e);
            case ChartOfAccountsEvent.AccountRemoved e -> accountRemoved(e);
            case ChartOfAccountsEvent.AccountRenamed e -> accountRenamed(e);
            case ChartOfAccountsEvent.AccountDeactivated e -> accountDeactivated(e);
            case ChartOfAccountsEvent.AccountReactivated e -> accountReactivated(e);
            case ChartOfAccountsEvent.CurrencyEnabled e -> currencyEnabled(e);
            case ChartOfAccountsEvent.CurrencyDisabled e -> currencyDisabled(e);
            case ChartOfAccountsEvent.BooksClosed e -> booksClosed(e);
            case ChartOfAccountsEvent.BooksReopened e -> booksReopened(e);
        }
    }
}
