package io.joshuasalcedo.accounting.domain.core.account;

import java.util.Arrays;
import java.util.List;
import java.util.Optional;

/**
 * The fixed account types, as in QuickBooks. Each belongs to one {@link AccountCategory} and
 * holds its own list of {@link DetailType}s and its own range of account codes.
 */
public enum AccountType {
    ACCOUNTS_RECEIVABLE("Accounts receivable (A/R)", AccountCategory.ASSET, Term.CURRENT, 11000, 11999, DetailType.AccountsReceivable.class),
    CURRENT_ASSETS("Current assets", AccountCategory.ASSET, Term.CURRENT, 12000, 14999, DetailType.CurrentAssets.class),
    CASH_AND_CASH_EQUIVALENTS("Cash and cash equivalents", AccountCategory.ASSET, Term.CURRENT, 10000, 10999, DetailType.CashAndCashEquivalents.class),
    FIXED_ASSETS("Fixed assets", AccountCategory.ASSET, Term.NON_CURRENT, 15000, 17999, DetailType.FixedAssets.class),
    NON_CURRENT_ASSETS("Non-current assets", AccountCategory.ASSET, Term.NON_CURRENT, 18000, 19999, DetailType.NonCurrentAssets.class),
    ACCOUNTS_PAYABLE("Accounts payable (A/P)", AccountCategory.LIABILITY, Term.CURRENT, 20000, 20999, DetailType.AccountsPayable.class),
    CREDIT_CARD("Credit card", AccountCategory.LIABILITY, Term.CURRENT, 21000, 21999, DetailType.CreditCard.class),
    CURRENT_LIABILITIES("Current liabilities", AccountCategory.LIABILITY, Term.CURRENT, 22000, 24999, DetailType.CurrentLiabilities.class),
    NON_CURRENT_LIABILITIES("Non-current liabilities", AccountCategory.LIABILITY, Term.NON_CURRENT, 25000, 29999, DetailType.NonCurrentLiabilities.class),
    OWNERS_EQUITY("Owner's equity", AccountCategory.EQUITY, null, 30000, 39999, DetailType.OwnersEquity.class),
    INCOME("Income", AccountCategory.REVENUE, null, 40000, 49999, DetailType.Income.class),
    OTHER_INCOME("Other income", AccountCategory.REVENUE, null, 80000, 89999, DetailType.OtherIncome.class),
    COST_OF_SALES("Cost of Sales", AccountCategory.EXPENSE, null, 50000, 59999, DetailType.CostOfSales.class),
    EXPENSES("Expenses", AccountCategory.EXPENSE, null, 60000, 79999, DetailType.Expenses.class),
    OTHER_EXPENSE("Other expense", AccountCategory.EXPENSE, null, 90000, 99999, DetailType.OtherExpense.class);

    private final String displayName;
    private final AccountCategory category;
    private final Term term;
    private final int firstCode;
    private final int lastCode;
    private final Class<? extends DetailType> details;

    AccountType(String displayName, AccountCategory category, Term term, int firstCode, int lastCode,
                Class<? extends DetailType> details) {
        this.displayName = displayName;
        this.category = category;
        this.term = term;
        this.firstCode = firstCode;
        this.lastCode = lastCode;
        this.details = details;
    }

    public String displayName() { return displayName; }

    public AccountCategory category() { return category; }

    /** Current or non-current; only asset and liability types have one. */
    public Optional<Term> term() { return Optional.ofNullable(term); }

    /** The first account code of this type, e.g. 10000. */
    public int firstCode() { return firstCode; }

    /** The last account code of this type, e.g. 10999. */
    public int lastCode() { return lastCode; }

    /** Whether {@code id} is in this type's code range. */
    public boolean accepts(AccountId id) {
        int n = id.number();
        return n >= firstCode && n <= lastCode;
    }

    /** The code range as text, e.g. "10000-10999". */
    public String codeRange() { return firstCode + "-" + lastCode; }

    /** The account type whose code range holds {@code id}. */
    public static AccountType forId(AccountId id) {
        for (AccountType t : values()) {
            if (t.accepts(id)) return t;
        }
        throw new IllegalArgumentException("No account type uses code " + id);
    }

    /** The details an account of this type can have. */
    public List<DetailType> details() {
        return Arrays.asList(details.getEnumConstants());
    }

    /** The types in {@code category}. */
    public static List<AccountType> of(AccountCategory category) {
        return Arrays.stream(values()).filter(t -> t.category == category).toList();
    }
}
