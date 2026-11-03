package io.joshuasalcedo.accounting.domain;

/** The two sides of a double-entry posting. */
public enum Side {
    DEBIT("Debit"),
    CREDIT("Credit");

    private final String displayName;

    Side(String displayName) {
        this.displayName = displayName;
    }

    public String displayName() { return displayName; }

    public Side opposite() {
        return this == DEBIT ? CREDIT : DEBIT;
    }
}
