package io.joshuasalcedo.accounting.domain.bank.statement;

import io.joshuasalcedo.accounting.domain.bank.service.StatementCheck;
import io.joshuasalcedo.accounting.domain.core.money.Currency;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * A whole statement for one bank account, in the form every importer must produce. Only the lines
 * are required. The rest is optional, but the more an importer fills in, the more
 * {@code StatementCheck} can prove: that no line is missing and every amount was read right.
 *
 * @param source         where it came from, e.g. "BDO CSV" or "GCash export"; for people, not logic
 * @param currency       the statement's currency, if it says; must be the bank account's currency
 * @param from           the first day the statement covers; null if not given
 * @param to             the last day the statement covers; null if not given
 * @param openingBalance the balance before the first line; null if not given
 * @param closingBalance the balance after the last line; null if not given
 * @param lines          the lines, in the statement's order (oldest or newest first)
 */
public record BankStatement(String source, Currency currency, LocalDate from, LocalDate to,
                            BigDecimal openingBalance, BigDecimal closingBalance, List<StatementLine> lines) {

    public BankStatement {
        source = source == null || source.isBlank() ? "unknown" : source.strip();
        lines = List.copyOf(Objects.requireNonNull(lines, "lines"));
        if (from != null && to != null && from.isAfter(to)) {
            throw new IllegalArgumentException("Statement period starts " + from + ", after it ends " + to);
        }
    }

    /** Just lines, nothing else known. */
    public static BankStatement of(String source, List<StatementLine> lines) {
        return new BankStatement(source, null, null, null, null, null, lines);
    }

    /**
     * The same statement with every balance turned around (opening, closing and each line's
     * running balance), the amounts unchanged. A card or loan statement shows what you owe as a
     * positive balance; the library counts money in as positive, so for those accounts it reads
     * the statement this way.
     */
    public BankStatement withBalancesNegated() {
        return new BankStatement(source, currency, from, to,
                openingBalance == null ? null : openingBalance.negate(),
                closingBalance == null ? null : closingBalance.negate(),
                lines.stream().map(l -> l.runningBalance() == null ? l : l.withRunningBalance(l.runningBalance().negate())).toList());
    }

    public Optional<BigDecimal> opening() {
        return Optional.ofNullable(openingBalance);
    }

    public Optional<BigDecimal> closing() {
        return Optional.ofNullable(closingBalance);
    }
}
