package io.joshuasalcedo.accounting.domain.bank.review;

import io.joshuasalcedo.accounting.domain.bank.entity.BankTransaction;
import io.joshuasalcedo.accounting.domain.bank.statement.StatementLine;
import io.joshuasalcedo.accounting.domain.bank.statement.StatementProblem;
import java.util.List;

/**
 * What an import did.
 *
 * @param imported the new bank transactions; save them
 * @param skipped  the lines already imported before, or repeated in the file with the same bank reference
 * @param problems what is wrong with the statement; when there are any, nothing was imported
 */
public record ImportResult(List<BankTransaction> imported, List<StatementLine> skipped, List<StatementProblem> problems) {
    public ImportResult {
        imported = List.copyOf(imported);
        skipped = List.copyOf(skipped);
        problems = List.copyOf(problems);
    }

    public boolean hasProblems() {
        return !problems.isEmpty();
    }
}
