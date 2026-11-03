package io.joshuasalcedo.accounting.domain.bank.service;

import io.joshuasalcedo.accounting.domain.bank.statement.BankStatement;
import io.joshuasalcedo.accounting.domain.bank.statement.StatementLine;
import io.joshuasalcedo.accounting.domain.bank.statement.StatementProblem;
import io.joshuasalcedo.accounting.domain.core.money.Currency;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Checks a {@link BankStatement} meets the import contract, and finds every problem at once
 * instead of stopping at the first:
 * <ul>
 *   <li>the statement is in the bank account's currency, and no amount has more decimals than it allows;</li>
 *   <li>every line falls inside the statement period, if one is given;</li>
 *   <li>the running balances follow from the amounts, line by line, oldest first or newest first:
 *       a wrong sign, a misread number or a missing line shows up here;</li>
 *   <li>the opening balance plus every line comes to the closing balance, if both are given.</li>
 * </ul>
 */
public final class StatementCheck {

    /** Every problem with {@code statement} for a bank account kept in {@code accountCurrency}; empty if none. */
    public List<StatementProblem> check(BankStatement statement, Currency accountCurrency) {
        Objects.requireNonNull(statement, "statement");
        Objects.requireNonNull(accountCurrency, "accountCurrency");
        List<StatementProblem> problems = new ArrayList<>();
        if (statement.currency() != null && !statement.currency().equals(accountCurrency)) {
            problems.add(new StatementProblem(0, "The statement is in " + statement.currency().code()
                    + " but the bank account is in " + accountCurrency.code()));
        }
        List<StatementLine> lines = statement.lines();
        for (int i = 0; i < lines.size(); i++) {
            StatementLine line = lines.get(i);
            int number = i + 1;
            if (line.amount().stripTrailingZeros().scale() > accountCurrency.decimalPlaces()) {
                problems.add(new StatementProblem(number, line.amount().toPlainString() + " has more decimals than "
                        + accountCurrency.code() + " allows"));
            }
            if (statement.from() != null && line.date().isBefore(statement.from())
                    || statement.to() != null && line.date().isAfter(statement.to())) {
                problems.add(new StatementProblem(number, "Dated " + line.date() + ", outside the statement period "
                        + statement.from() + " to " + statement.to()));
            }
        }
        problems.addAll(checkBalances(statement));
        return problems;
    }

    private static List<StatementProblem> checkBalances(BankStatement statement) {
        List<StatementLine> lines = statement.lines();
        if (lines.isEmpty()) {
            return closingOnly(statement);
        }
        List<StatementProblem> oldestFirst = followBalances(statement, false);
        if (oldestFirst.isEmpty()) return oldestFirst;
        List<StatementProblem> newestFirst = followBalances(statement, true);
        if (newestFirst.isEmpty()) return newestFirst;
        return oldestFirst.size() <= newestFirst.size() ? oldestFirst : newestFirst;
    }

    /** Follows the balance through the lines; when {@code reversed}, the statement lists newest first. */
    private static List<StatementProblem> followBalances(BankStatement statement, boolean reversed) {
        List<StatementLine> lines = statement.lines();
        List<StatementProblem> problems = new ArrayList<>();
        BigDecimal balance = statement.openingBalance();
        for (int k = 0; k < lines.size(); k++) {
            int index = reversed ? lines.size() - 1 - k : k;
            StatementLine line = lines.get(index);
            if (balance != null) {
                balance = balance.add(line.amount());
                if (line.runningBalance() != null && line.runningBalance().compareTo(balance) != 0) {
                    problems.add(new StatementProblem(index + 1, "The running balance shows "
                            + line.runningBalance().toPlainString() + " but the lines add up to "
                            + balance.toPlainString() + "; a line may be missing or an amount misread"));
                    balance = line.runningBalance(); // carry on from what the bank says
                }
            } else if (line.runningBalance() != null) {
                balance = line.runningBalance(); // the first known balance: start from here
            }
        }
        if (statement.closingBalance() != null && balance != null
                && balance.compareTo(statement.closingBalance()) != 0) {
            problems.add(new StatementProblem(0, "The lines end at " + balance.toPlainString()
                    + " but the closing balance is " + statement.closingBalance().toPlainString()));
        }
        return problems;
    }

    private static List<StatementProblem> closingOnly(BankStatement statement) {
        if (statement.openingBalance() != null && statement.closingBalance() != null
                && statement.openingBalance().compareTo(statement.closingBalance()) != 0) {
            return List.of(new StatementProblem(0, "There are no lines, but the balance moved from "
                    + statement.openingBalance().toPlainString() + " to " + statement.closingBalance().toPlainString()));
        }
        return List.of();
    }
}
