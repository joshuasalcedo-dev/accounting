package io.joshuasalcedo.accounting.domain.core.account;

import io.joshuasalcedo.accounting.domain.Side;

public enum AccountCategory {
    ASSET("Asset", "asset", "assets", Side.DEBIT),
    LIABILITY("Liability", "liability", "liabilities", Side.CREDIT),
    EQUITY("Equity", "equity", "equity", Side.CREDIT),
    REVENUE("Revenue", "revenue", "revenues", Side.CREDIT),
    EXPENSE("Expense", "expense", "expenses", Side.DEBIT);

    private final String displayName;
    private final String singular;
    private final String plural;
    private final Side normalSide;

    AccountCategory(String displayName, String singular, String plural, Side normalSide) {
        this.displayName = displayName;
        this.singular = singular;
        this.plural = plural;
        this.normalSide = normalSide;
    }

    public String displayName() { return displayName; }
    public String singular()    { return singular; }
    public String plural()      { return plural; }

    /** The side that increases accounts in this category. Contra types flip it. */
    public Side normalSide()    { return normalSide; }

}