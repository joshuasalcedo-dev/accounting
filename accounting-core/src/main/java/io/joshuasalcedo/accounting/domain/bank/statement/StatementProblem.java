package io.joshuasalcedo.accounting.domain.bank.statement;

import java.util.Objects;

/**
 * Something wrong with a statement, found before anything is imported.
 *
 * @param line    the line it is on, counting from 1 in the statement's order; 0 for the statement as a whole
 * @param message what is wrong, for a person or an AI to fix
 */
public record StatementProblem(int line, String message) {

    public StatementProblem {
        Objects.requireNonNull(message, "message");
        if (line < 0) {
            throw new IllegalArgumentException("Line must be 0 or more: " + line);
        }
    }

    @Override
    public String toString() {
        return (line == 0 ? "Statement" : "Line " + line) + ": " + message;
    }
}
