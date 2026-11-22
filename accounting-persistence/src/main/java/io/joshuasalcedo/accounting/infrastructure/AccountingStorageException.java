package io.joshuasalcedo.accounting.infrastructure;

/**
 * The database failed: it could not be reached, a statement failed, or a row was changed by
 * someone else since it was loaded ({@link #isConflict()}). Nothing from the failed change was
 * saved.
 */
public class AccountingStorageException extends RuntimeException {

    private final boolean conflict;

    public AccountingStorageException(String message, Throwable cause) {
        super(message, cause);
        this.conflict = false;
    }

    private AccountingStorageException(String message, boolean conflict) {
        super(message);
        this.conflict = conflict;
    }

    /** Someone else saved the same thing first; load it again and redo the change. */
    public static AccountingStorageException conflict(String what) {
        return new AccountingStorageException(what + " was changed by someone else since it was loaded; load it again", true);
    }

    public boolean isConflict() {
        return conflict;
    }
}
