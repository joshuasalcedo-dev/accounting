package io.joshuasalcedo.accounting.application.template;

import io.joshuasalcedo.accounting.domain.core.account.Account;
import io.joshuasalcedo.accounting.domain.core.account.AccountId;
import io.joshuasalcedo.accounting.domain.core.account.DetailType;

import io.joshuasalcedo.accounting.domain.core.money.Currency;

import java.util.Objects;
import java.util.Optional;

/**
 * One account in a {@link ChartTemplate}: what to create, but not yet an account of any business.
 * It may name its own currency (a USD income account in books kept in pesos); without one it is kept
 * in the books' base currency, chosen when a business's chart is created from it.
 *
 * @param id       the account code, inside the detail type's account type range
 * @param name     the account's starting name; the business may rename it
 * @param detail   what the account holds
 * @param currency the account's own currency, or {@code null} for the books' base currency
 */
public record AccountTemplate(AccountId id, String name, DetailType detail, Currency currency) {

    /** An account kept in the books' base currency. */
    public AccountTemplate(AccountId id, String name, DetailType detail) {
        this(id, name, detail, null);
    }

    public AccountTemplate {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(detail, "detail");
        name = name.strip();
        if (name.isEmpty()) {
            throw new IllegalArgumentException("Account " + id + " needs a name");
        }
        if (!detail.type().accepts(id)) {
            throw new IllegalArgumentException("Account " + id + " is outside " + detail.type().displayName()
                    + " (" + detail.type().firstCode() + "-" + detail.type().lastCode() + ")");
        }
    }

    public static AccountTemplate of(String code, String name, DetailType detail) {
        return new AccountTemplate(new AccountId(code), name, detail);
    }

    /** An account kept in its own {@code currency}, whatever the books' base currency. */
    public static AccountTemplate of(String code, String name, DetailType detail, Currency currency) {
        return new AccountTemplate(new AccountId(code), name, detail, Objects.requireNonNull(currency, "currency"));
    }

    /** The account's own currency, if it names one; otherwise it is kept in the base currency. */
    public Optional<Currency> ownCurrency() {
        return Optional.ofNullable(currency);
    }

    /** A new, active account made from this template: in its own currency, or else in {@code baseCurrency}. */
    public Account toAccount(Currency baseCurrency) {
        Objects.requireNonNull(baseCurrency, "baseCurrency");
        return Account.create(id, detail, name, currency != null ? currency : baseCurrency);
    }
}
