package io.joshuasalcedo.accounting.contract;

/** Where a bill or an invoice is. */
public enum DocumentStatus {
    /** Owed, but not in the books yet: voiding it leaves no trace in them. */
    ENTERED,
    /** In the books, nothing paid yet. */
    POSTED,
    PARTLY_PAID,
    PAID,
    VOIDED
}
