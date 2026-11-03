package io.joshuasalcedo.accounting.domain.bank.statement;

import io.joshuasalcedo.accounting.domain.core.money.Currency;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.Objects;
import java.util.Optional;

/**
 * One line of a bank statement, in the form every importer must produce, however it read the
 * statement (a CSV, an Excel sheet, a PDF, a bank API, an AI). Only {@code date} and
 * {@code amount} are required; everything else is optional and only makes the import checkable or
 * the review easier.
 *
 * <p><b>The amount is signed from the account holder's point of view: positive is money in,
 * negative is money out.</b> A bank statement's "Debit" column is money <i>out</i> and its "Credit"
 * column is money <i>in</i>; use {@link #fromStatementColumns} to convert them, never copy a
 * statement debit into a ledger debit.
 *
 * @param date             the day the bank booked it
 * @param amount           money in (positive) or out (negative), in the bank account's currency; never zero
 * @param time             the time of day, if the statement gives one; null otherwise
 * @param description      the bank's text for it, e.g. "GRAB*RIDE MANILA"; blank if none
 * @param bankReference    the bank's own id for the line; null if none. Keep it as text: never let a
 *                         spreadsheet turn it into a number like 9.27E+12
 * @param runningBalance   the account balance after this line, if the statement shows one; used to
 *                         prove the import is complete and correct
 * @param counterparty     who paid or was paid, if the statement names them separately; null otherwise
 * @param transactionType  the bank's own type for it, e.g. "POS", "TRANSFER", "FEE"; null if none
 * @param fee              a charge the bank or platform took from this line, already left out of
 *                         {@code amount} (so the gross is amount + fee for money in); null if none
 * @param originalAmount   the amount in another currency before the bank converted it, e.g. a card
 *                         purchase abroad; null if none
 * @param originalCurrency the currency of {@code originalAmount}; set exactly when it is
 * @param raw              the original row as read, for checking and for an AI; null if not kept
 */
public record StatementLine(LocalDate date, BigDecimal amount, LocalTime time, String description,
                            String bankReference, BigDecimal runningBalance, String counterparty,
                            String transactionType, BigDecimal fee, BigDecimal originalAmount,
                            Currency originalCurrency, String raw) {

    public StatementLine {
        Objects.requireNonNull(date, "date");
        Objects.requireNonNull(amount, "amount");
        description = description == null ? "" : description.strip();
        bankReference = blankToNull(bankReference);
        counterparty = blankToNull(counterparty);
        transactionType = blankToNull(transactionType);
        if (amount.signum() == 0) {
            throw new IllegalArgumentException("A statement line needs an amount other than zero");
        }
        if (fee != null && fee.signum() < 0) {
            throw new IllegalArgumentException("A fee is never negative: " + fee);
        }
        if ((originalAmount == null) != (originalCurrency == null)) {
            throw new IllegalArgumentException("An original amount needs its currency, and only then");
        }
    }

    /** The four most common fields; everything else empty. */
    public StatementLine(LocalDate date, BigDecimal amount, String description, String bankReference) {
        this(date, amount, null, description, bankReference, null, null, null, null, null, null, null);
    }

    public static StatementLine of(LocalDate date, String amount, String description) {
        return new StatementLine(date, new BigDecimal(amount), description, null);
    }

    /**
     * A line from a statement with separate Debit and Credit columns, the bank's way round: its
     * debit is money out, its credit is money in. Either may be null or zero; not both.
     */
    public static StatementLine fromStatementColumns(LocalDate date, BigDecimal statementDebit,
                                                     BigDecimal statementCredit, String description,
                                                     String bankReference) {
        BigDecimal out = statementDebit == null ? BigDecimal.ZERO : statementDebit.abs();
        BigDecimal in = statementCredit == null ? BigDecimal.ZERO : statementCredit.abs();
        return new StatementLine(date, in.subtract(out), description, bankReference);
    }

    /** This line with a running balance, as the statement showed it. */
    public StatementLine withRunningBalance(BigDecimal balance) {
        return new StatementLine(date, amount, time, description, bankReference, balance, counterparty,
                transactionType, fee, originalAmount, originalCurrency, raw);
    }

    public Optional<BigDecimal> balanceAfter() {
        return Optional.ofNullable(runningBalance);
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }
}
