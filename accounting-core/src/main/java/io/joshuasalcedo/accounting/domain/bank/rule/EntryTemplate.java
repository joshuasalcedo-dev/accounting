package io.joshuasalcedo.accounting.domain.bank.rule;

import io.joshuasalcedo.accounting.domain.Side;
import io.joshuasalcedo.accounting.domain.bank.entity.BankTransaction;
import io.joshuasalcedo.accounting.domain.core.account.AccountId;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * How to book a bank transaction, without the transaction itself: which accounts take the other
 * side of the entry and what share of the amount each gets, e.g. 100% to Travel, or 90% to Sales
 * and 10% to Platform fees. The same template is saved in a rule, carried by a suggestion, or built
 * by a person reviewing.
 *
 * <p>Applied to a transaction ({@link #linesFor}), every account is booked on the transaction's
 * counter side: debited when money went out, credited when money came in. Amounts are rounded to
 * the currency's decimals and any rounding difference goes to the last account, so they always add
 * up to the transaction.
 *
 * @param shares the accounts and their percentages; they add up to 100
 * @param memo   the journal entry's description; null to use the bank's description
 */
public record EntryTemplate(List<Share> shares, String memo) {

    /**
     * One account and its share.
     *
     * @param percentage more than 0, at most 100
     */
    public record Share(AccountId accountId, BigDecimal percentage) {
        public Share {
            Objects.requireNonNull(accountId, "accountId");
            Objects.requireNonNull(percentage, "percentage");
            if (percentage.signum() <= 0 || percentage.compareTo(HUNDRED) > 0) {
                throw new IllegalArgumentException("A share must be more than 0% and at most 100%: " + percentage);
            }
        }

        public static Share of(AccountId accountId, String percentage) {
            return new Share(accountId, new BigDecimal(percentage));
        }
    }

    /**
     * One line the template gives for a particular transaction.
     *
     * @param side   the transaction's counter side
     * @param amount in the transaction's currency; positive
     */
    public record PlannedLine(AccountId accountId, Side side, BigDecimal amount) {
        public PlannedLine {
            Objects.requireNonNull(accountId, "accountId");
            Objects.requireNonNull(side, "side");
            Objects.requireNonNull(amount, "amount");
            if (amount.signum() <= 0) {
                throw new IllegalArgumentException("A planned amount must be positive: " + amount);
            }
        }
    }

    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);

    public EntryTemplate {
        shares = List.copyOf(Objects.requireNonNull(shares, "shares"));
        memo = memo == null || memo.isBlank() ? null : memo.strip();
        if (shares.isEmpty()) {
            throw new IllegalArgumentException("A template needs at least one account");
        }
        BigDecimal total = shares.stream().map(Share::percentage).reduce(BigDecimal.ZERO, BigDecimal::add);
        if (total.compareTo(HUNDRED) != 0) {
            throw new IllegalArgumentException("A template's shares must add up to 100%, not " + total.toPlainString() + "%");
        }
        Set<AccountId> seen = new HashSet<>();
        for (Share share : shares) {
            if (!seen.add(share.accountId())) {
                throw new IllegalArgumentException("Account " + share.accountId() + " appears twice in the template");
            }
        }
    }

    /** Everything to one account. */
    public static EntryTemplate to(AccountId accountId) {
        return new EntryTemplate(List.of(new Share(accountId, HUNDRED)), null);
    }

    /** Split across several accounts. */
    public static EntryTemplate split(String memo, Share... shares) {
        return new EntryTemplate(Arrays.asList(shares), memo);
    }

    /** The same template with another memo. */
    public EntryTemplate withMemo(String newMemo) {
        return new EntryTemplate(shares, newMemo);
    }

    public Optional<String> memoIfAny() {
        return Optional.ofNullable(memo);
    }

    /** The accounts the template books to. */
    public List<AccountId> accounts() {
        return shares.stream().map(Share::accountId).toList();
    }

    /** The lines for {@code transaction}: each account on its counter side, amounts adding up to it. */
    public List<PlannedLine> linesFor(BankTransaction transaction) {
        Objects.requireNonNull(transaction, "transaction");
        BigDecimal total = transaction.amount().abs();
        int decimals = transaction.currency().decimalPlaces();
        Side side = transaction.counterSide();
        List<PlannedLine> lines = new ArrayList<>();
        BigDecimal allocated = BigDecimal.ZERO;
        for (int i = 0; i < shares.size(); i++) {
            Share share = shares.get(i);
            BigDecimal amount = i == shares.size() - 1
                    ? total.subtract(allocated)
                    : total.multiply(share.percentage()).divide(HUNDRED, decimals, RoundingMode.HALF_EVEN);
            allocated = allocated.add(amount);
            if (amount.signum() > 0) {
                lines.add(new PlannedLine(share.accountId(), side, amount));
            }
        }
        return lines;
    }
}
