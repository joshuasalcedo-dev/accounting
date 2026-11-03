package io.joshuasalcedo.accounting.domain.bank.service;

import io.joshuasalcedo.accounting.domain.bank.entity.BankAccount;
import io.joshuasalcedo.accounting.domain.bank.entity.BankTransaction;
import io.joshuasalcedo.accounting.domain.core.account.Account;
import io.joshuasalcedo.accounting.domain.core.account.ChartOfAccounts;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Turns a {@link BankStatement} into bank transactions for one bank account, waiting for review.
 * The statement is checked first ({@link StatementCheck}); one with problems imports nothing.
 *
 * <p>Importing the same statement again adds nothing. Each line gets an import key: the bank's
 * own reference when it gives one; otherwise a fingerprint of its date, amount, description and
 * which occurrence it is in the file. So two identical lines on the same day (two 50.00 coffees)
 * are both kept, and both skipped when the file is imported again.
 *
 * <p>It works only on what it is given; the caller saves the new transactions and publishes
 * their events.
 */
public final class BankStatementImport {

    /**
     * What an import did.
     *
     * @param imported the new bank transactions; save them
     * @param skipped  the lines already imported before, or repeated in the file with the same bank reference
     * @param problems what is wrong with the statement; when there are any, nothing was imported
     */
    public record Result(List<BankTransaction> imported, List<StatementLine> skipped, List<StatementProblem> problems) {
        public Result {
            imported = List.copyOf(imported);
            skipped = List.copyOf(skipped);
            problems = List.copyOf(problems);
        }

        public boolean hasProblems() {
            return !problems.isEmpty();
        }
    }

    private final StatementCheck check = new StatementCheck();

    /**
     * Checks {@code statement}, then imports it into {@code bankAccount} if it has no problems.
     *
     * @param alreadyImported finds keys imported before, e.g. {@code bankTransactionRepository::existsByImportKey}
     * @throws IllegalArgumentException if the bank account is not in {@code chart}
     */
    public Result importStatement(ChartOfAccounts chart, BankAccount bankAccount, BankStatement statement,
                                  ImportedKeys alreadyImported) {
        Objects.requireNonNull(statement, "statement");
        Account ledgerAccount = ledgerAccount(chart, bankAccount);
        List<StatementProblem> problems = check.check(statement, ledgerAccount.currency());
        if (!problems.isEmpty()) {
            return new Result(List.of(), List.of(), problems);
        }
        return importLines(chart, bankAccount, statement.lines(), alreadyImported);
    }

    /**
     * Imports {@code lines} into {@code bankAccount} without the statement checks; prefer
     * {@link #importStatement}.
     *
     * @param alreadyImported finds keys imported before, e.g. {@code bankTransactionRepository::existsByImportKey}
     * @throws IllegalArgumentException if the bank account is not in {@code chart}, or a line's amount
     *                                  has more decimals than the account's currency allows
     */
    public Result importLines(ChartOfAccounts chart, BankAccount bankAccount, List<StatementLine> lines,
                              ImportedKeys alreadyImported) {
        Objects.requireNonNull(lines, "lines");
        Objects.requireNonNull(alreadyImported, "alreadyImported");
        Account ledgerAccount = ledgerAccount(chart, bankAccount);

        List<BankTransaction> imported = new ArrayList<>();
        List<StatementLine> skipped = new ArrayList<>();
        Map<String, Integer> occurrences = new HashMap<>();
        Set<String> keysInThisFile = new HashSet<>();
        for (StatementLine line : lines) {
            String key = importKey(line, occurrences);
            if (!keysInThisFile.add(key) || alreadyImported.existsByImportKey(bankAccount.id(), key)) {
                skipped.add(line);
                continue;
            }
            imported.add(BankTransaction.imported(bankAccount, ledgerAccount.currency(), line.date(),
                    line.amount(), line.description(), line.bankReference(), key));
        }
        return new Result(imported, skipped, List.of());
    }

    private static Account ledgerAccount(ChartOfAccounts chart, BankAccount bankAccount) {
        Objects.requireNonNull(chart, "chart");
        Objects.requireNonNull(bankAccount, "bankAccount");
        if (!bankAccount.chartId().equals(chart.id())) {
            throw new IllegalArgumentException(bankAccount + " belongs to another set of books");
        }
        return chart.find(bankAccount.accountId()).orElseThrow(() -> new IllegalArgumentException(
                "Ledger account " + bankAccount.accountId() + " of " + bankAccount + " is not in the chart"));
    }

    /** The bank's reference if any; otherwise a fingerprint plus which occurrence of it this is. */
    private static String importKey(StatementLine line, Map<String, Integer> occurrences) {
        if (line.bankReference() != null) {
            return "ref:" + line.bankReference();
        }
        String base = line.date() + "|" + normalise(line.amount()) + "|"
                + line.description().toLowerCase(Locale.ROOT).replaceAll("\\s+", " ");
        int occurrence = occurrences.merge(base, 1, Integer::sum);
        return "fp:" + sha256(base + "|" + occurrence);
    }

    private static String normalise(BigDecimal amount) {
        return amount.stripTrailingZeros().toPlainString();
    }

    private static String sha256(String text) {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash, 0, 16);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is not available", e);
        }
    }
}
