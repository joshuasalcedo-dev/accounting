package io.joshuasalcedo.accounting.web;

import io.joshuasalcedo.accounting.application.NotFoundException;
import io.joshuasalcedo.accounting.contract.Problem;
import io.joshuasalcedo.accounting.infrastructure.AccountingStorageException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.stream.Collectors;

/**
 * Why the books refused a call, as RFC 9457 problem details: 404 for no such thing, 409 for a thing changed meanwhile
 * or in a state that does not allow it (paying a voided bill), 400 for anything else the domain refuses or the request
 * gets wrong. {@link #of} says the same for other ways in (Kafka).
 */
@RestControllerAdvice(assignableTypes = {ContactControllers.Vendors.class, ContactControllers.Customers.class,
        ContactControllers.Agents.class, ContactControllers.Principals.class, DocumentControllers.Products.class,
        DocumentControllers.Bills.class, DocumentControllers.Invoices.class})
public class AccountingProblems {

    /** The problem a refusal stands for; a failure that is not a refusal is a 500, its detail not shown. */
    public static Problem of(Throwable e) {
        return switch (e) {
            case NotFoundException n -> new Problem(404, "Not found", n.getMessage());
            case AccountingStorageException s when s.isConflict() ->
                    new Problem(409, "Changed meanwhile", s.getMessage() + "; load it again and retry");
            case IllegalStateException s -> new Problem(409, "Not allowed now", s.getMessage());
            case IllegalArgumentException a -> new Problem(400, "Refused", a.getMessage());
            case NullPointerException n -> new Problem(400, "Missing", n.getMessage());
            default -> new Problem(500, "Failed", "The books could not do that");
        };
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    ResponseEntity<ProblemDetail> invalid(MethodArgumentNotValidException e) {
        String detail = e.getBindingResult().getFieldErrors().stream()
                .map(f -> f.getField() + " " + f.getDefaultMessage()).collect(Collectors.joining("; "));
        return problem(new Problem(400, "Invalid request", detail));
    }

    @ExceptionHandler({IllegalArgumentException.class, IllegalStateException.class, NullPointerException.class,
                       AccountingStorageException.class})
    ResponseEntity<ProblemDetail> refused(RuntimeException e) {
        Problem problem = of(e);
        if (problem.status() == 500) {
            throw e;
        }
        return problem(problem);
    }

    private static ResponseEntity<ProblemDetail> problem(Problem p) {
        ProblemDetail detail = ProblemDetail.forStatusAndDetail(HttpStatus.valueOf(p.status()), p.detail());
        detail.setTitle(p.title());
        return ResponseEntity.status(p.status()).body(detail);
    }
}
