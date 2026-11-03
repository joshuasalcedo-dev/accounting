package io.joshuasalcedo.accounting.domain.core.report;

import io.joshuasalcedo.accounting.domain.core.account.Account;
import io.joshuasalcedo.accounting.domain.core.account.AccountId;

import java.math.BigDecimal;
import java.util.Objects;
import java.util.Optional;

/**
 * One line of a report: a section header, an account, a subtotal or a total.
 *
 * @param kind      what the line is
 * @param label     the text shown, e.g. "Current assets" or "Cash on hand"
 * @param amount    the amount; null only for a header
 * @param level     indentation: 0 for a top section, 1 for the lines under it, and so on
 * @param accountId the account an {@link Kind#ACCOUNT} line shows; null for every other kind
 */
public record ReportLine(Kind kind, String label, BigDecimal amount, int level, AccountId accountId) {

    public enum Kind {
        /** A section title with no amount, e.g. "Assets". */
        HEADER,
        /** One account's amount. */
        ACCOUNT,
        /** The sum of a section, e.g. "Total current assets". */
        SUBTOTAL,
        /** A main result, e.g. "Total assets" or "Net income". */
        TOTAL
    }

    public ReportLine {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(label, "label");
        if (label.isBlank()) {
            throw new IllegalArgumentException("Report line label must not be blank");
        }
        if (level < 0) {
            throw new IllegalArgumentException("Report line level must not be negative: " + level);
        }
        if (kind == Kind.HEADER && amount != null) {
            throw new IllegalArgumentException("A header line has no amount: " + label);
        }
        if (kind != Kind.HEADER && amount == null) {
            throw new IllegalArgumentException("A " + kind + " line needs an amount: " + label);
        }
        if ((kind == Kind.ACCOUNT) != (accountId != null)) {
            throw new IllegalArgumentException(
                    "Only an ACCOUNT line has an account id, and it must have one: " + label);
        }
    }

    public static ReportLine header(String label, int level) {
        return new ReportLine(Kind.HEADER, label, null, level, null);
    }

    public static ReportLine account(Account account, BigDecimal amount, int level) {
        Objects.requireNonNull(account, "account");
        return new ReportLine(Kind.ACCOUNT, account.name(), amount, level, account.id());
    }

    public static ReportLine subtotal(String label, BigDecimal amount, int level) {
        return new ReportLine(Kind.SUBTOTAL, label, amount, level, null);
    }

    public static ReportLine total(String label, BigDecimal amount) {
        return new ReportLine(Kind.TOTAL, label, amount, 0, null);
    }

    /** The amount; empty for a header. */
    public Optional<BigDecimal> amountIfAny() {
        return Optional.ofNullable(amount);
    }

    /** The account; present only on an {@link Kind#ACCOUNT} line. */
    public Optional<AccountId> account() {
        return Optional.ofNullable(accountId);
    }
}
