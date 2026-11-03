package io.joshuasalcedo.accounting.domain.core.report;

import io.joshuasalcedo.accounting.domain.Side;
import io.joshuasalcedo.accounting.domain.core.account.Account;

import java.math.BigDecimal;
import java.util.Objects;

/**
 * An account's balance, on the account's own normal side: a positive amount means the account
 * holds what it normally holds (cash on hand for an asset, money owed for a liability).
 *
 * @param account the account
 * @param amount  the balance on the account's normal side; negative if it went the other way
 */
public record AccountBalance(Account account, BigDecimal amount) {

    public AccountBalance {
        Objects.requireNonNull(account, "account");
        Objects.requireNonNull(amount, "amount");
    }

    /**
     * The amount as it counts toward its category's total. A contra account, such as Accumulated
     * depreciation, reduces its category, so its amount is subtracted.
     */
    public BigDecimal amountForCategory() {
        return account.details().contra() ? amount.negate() : amount;
    }

    /** The amount in the debit column of a trial balance; zero if it sits on the credit side. */
    public BigDecimal debit() {
        BigDecimal debit = account.normalSide() == Side.DEBIT ? amount : amount.negate();
        return debit.signum() > 0 ? debit : BigDecimal.ZERO;
    }

    /** The amount in the credit column of a trial balance; zero if it sits on the debit side. */
    public BigDecimal credit() {
        BigDecimal credit = account.normalSide() == Side.CREDIT ? amount : amount.negate();
        return credit.signum() > 0 ? credit : BigDecimal.ZERO;
    }
}
