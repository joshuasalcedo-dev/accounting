package io.joshuasalcedo.accounting.application.template;

import io.joshuasalcedo.accounting.domain.core.account.Account;
import io.joshuasalcedo.accounting.domain.core.account.AccountId;
import io.joshuasalcedo.accounting.domain.core.account.DetailType;

import io.joshuasalcedo.accounting.domain.core.money.Currency;

import java.util.Objects;

/**
 * One account in a {@link ChartTemplate}: what to create, but not yet an account of any business.
 * It has no currency; that is chosen when a business's chart is created from it.
 *
 * @param id     the account code, inside the detail type's account type range
 * @param name   the account's starting name; the business may rename it
 * @param detail what the account holds
 */
public record AccountTemplate(AccountId id, String name, DetailType detail) {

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

    /** A new, active account made from this template, kept in {@code currency}. */
    public Account toAccount(Currency currency) {
        return Account.create(id, detail, name, currency);
    }
}
