package io.joshuasalcedo.accounting.domain.core.account;

/** Whether an asset or liability is due within a year. */
public enum Term {
    CURRENT("Current"),
    NON_CURRENT("Non-current");

    private final String displayName;

    Term(String displayName) {
        this.displayName = displayName;
    }

    public String displayName() { return displayName; }
}
