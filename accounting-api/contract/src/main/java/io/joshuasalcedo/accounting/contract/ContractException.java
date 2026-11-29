package io.joshuasalcedo.accounting.contract;

import java.util.Objects;

/** A call the server refused, over a transport other than HTTP (over HTTP, Spring's client exception carries it). */
public class ContractException extends RuntimeException {

    private final Problem problem;

    public ContractException(Problem problem) {
        super(Objects.requireNonNull(problem, "problem").status() + " " + problem.title() + ": " + problem.detail());
        this.problem = problem;
    }

    public Problem problem() {
        return problem;
    }
}
