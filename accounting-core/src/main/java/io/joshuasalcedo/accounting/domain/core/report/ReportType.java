package io.joshuasalcedo.accounting.domain.core.report;

/** The kinds of report. The standard ones are fixed; {@link #CUSTOM} is for anything else. */
public enum ReportType {
    BALANCE_SHEET("Balance Sheet", "Statement of Financial Position", true),
    INCOME_STATEMENT("Income Statement", "Profit and Loss", false),
    TRIAL_BALANCE("Trial Balance", "Trial Balance", true),
    CASH_FLOW("Cash Flow Statement", "Statement of Cash Flows", false),
    CHANGES_IN_EQUITY("Statement of Changes in Equity", "Statement of Owner's Equity", false),
    GENERAL_LEDGER("General Ledger", "General Ledger Detail", false),
    /** A report defined by the user or an extension; it may cover a date or a period. */
    CUSTOM("Custom Report", "Custom Report", false);

    private final String displayName;
    private final String alsoKnownAs;
    private final boolean asOfDate;

    ReportType(String displayName, String alsoKnownAs, boolean asOfDate) {
        this.displayName = displayName;
        this.alsoKnownAs = alsoKnownAs;
        this.asOfDate = asOfDate;
    }

    public String displayName() { return displayName; }

    /** Its other common name, e.g. "Profit and Loss" for the Income Statement. */
    public String alsoKnownAs() { return alsoKnownAs; }

    /**
     * Whether the report shows balances on one date (Balance Sheet, Trial Balance) rather than
     * activity over a period. Not meaningful for {@link #CUSTOM}.
     */
    public boolean asOfDate() { return asOfDate; }
}
