package io.joshuasalcedo.accounting.application;

import io.joshuasalcedo.accounting.domain.core.money.FiatCurrency;
import io.joshuasalcedo.accounting.domain.core.account.Account;
import io.joshuasalcedo.accounting.domain.core.account.AccountId;
import io.joshuasalcedo.accounting.domain.core.account.ChartOfAccounts;
import io.joshuasalcedo.accounting.domain.core.account.DetailType;

import java.util.List;
import java.util.Objects;

import static io.joshuasalcedo.accounting.domain.core.account.DetailType.*;

/**
 * A starter chart of accounts for a small business: the accounts most businesses need, each at
 * a code inside its account type's range. Users rename, add or deactivate accounts from there.
 */
public final class DefaultChartOfAccounts {

    private DefaultChartOfAccounts() {
    }

    private record Entry(String code, String name, DetailType detail) {
    }

    private static final List<Entry> ENTRIES = List.of(
            // Cash and cash equivalents 10000-10999
            new Entry("10100", "Cash on hand", CashAndCashEquivalents.CASH_ON_HAND),
            new Entry("10200", "Cash in bank", CashAndCashEquivalents.CASH_AND_CASH_EQUIVALENTS),
            // Accounts receivable 11000-11999
            new Entry("11000", "Accounts receivable", AccountsReceivable.ACCOUNTS_RECEIVABLE_A_R),
            // Current assets 12000-14999
            new Entry("12000", "Allowance for bad debts", CurrentAssets.ALLOWANCE_FOR_BAD_DEBTS),
            new Entry("12100", "Inventory", CurrentAssets.INVENTORY),
            new Entry("12200", "Prepaid expenses", CurrentAssets.PREPAID_EXPENSES),
            new Entry("12300", "Input VAT", CurrentAssets.INPUT_VAT),
            new Entry("12400", "Undeposited funds", CurrentAssets.UNDEPOSITED_FUNDS),
            new Entry("12500", "Payment processor balances", CurrentAssets.PAYMENT_PROCESSOR_BALANCES),
            // Fixed assets 15000-17999
            new Entry("15000", "Furniture and fixtures", FixedAssets.FURNITURE_AND_FIXTURES),
            new Entry("15100", "Machinery and equipment", FixedAssets.MACHINERY_AND_EQUIPMENT),
            new Entry("15200", "Vehicles", FixedAssets.VEHICLES),
            new Entry("15900", "Accumulated depreciation",
                    FixedAssets.ACCUMULATED_DEPRECIATION_ON_PROPERTY_PLANT_AND_EQUIPMENT),
            // Non-current assets 18000-19999
            new Entry("18000", "Security deposits", NonCurrentAssets.SECURITY_DEPOSITS),
            // Accounts payable 20000-20999
            new Entry("20000", "Accounts payable", AccountsPayable.ACCOUNTS_PAYABLE_A_P),
            // Credit card 21000-21999
            new Entry("21000", "Credit card", CreditCard.CREDIT_CARD),
            // Current liabilities 22000-24999
            new Entry("22000", "Accrued liabilities", CurrentLiabilities.ACCRUED_LIABILITIES),
            new Entry("22100", "Payroll liabilities", CurrentLiabilities.PAYROLL_LIABILITIES),
            new Entry("22200", "Output VAT", CurrentLiabilities.OUTPUT_VAT),
            new Entry("22300", "Withholding tax payable", CurrentLiabilities.WITHHOLDING_TAX_PAYABLE),
            new Entry("22400", "Income tax payable", CurrentLiabilities.INCOME_TAX_PAYABLE),
            new Entry("22500", "Deferred revenue", CurrentLiabilities.DEFERRED_REVENUE),
            new Entry("22600", "Loan payable", CurrentLiabilities.LOAN_PAYABLE),
            // Non-current liabilities 25000-29999
            new Entry("25000", "Long-term debt", NonCurrentLiabilities.LONG_TERM_DEBT),
            // Owner's equity 30000-39999
            new Entry("30000", "Owner's equity", OwnersEquity.OWNERS_EQUITY),
            new Entry("30100", "Owner's drawings", OwnersEquity.PARTNER_DISTRIBUTIONS),
            new Entry("30200", "Opening balance equity", OwnersEquity.OPENING_BALANCE_EQUITY),
            new Entry("30300", "Retained earnings", OwnersEquity.RETAINED_EARNINGS),
            // Income 40000-49999
            new Entry("40000", "Sales", Income.SALES_OF_PRODUCT_INCOME),
            new Entry("40100", "Service income", Income.SERVICE_FEE_INCOME),
            new Entry("40200", "Discounts and refunds given", Income.DISCOUNTS_REFUNDS_GIVEN),
            // Cost of sales 50000-59999
            new Entry("50000", "Cost of sales", CostOfSales.COST_OF_SALES),
            // Expenses 60000-79999
            new Entry("60000", "Advertising and promotion", Expenses.ADVERTISING_PROMOTIONAL),
            new Entry("60100", "Bank charges", Expenses.BANK_CHARGES),
            new Entry("60200", "Contractors and freelancers", Expenses.CONTRACTORS_AND_FREELANCERS),
            new Entry("60300", "Insurance", Expenses.INSURANCE),
            new Entry("60400", "Interest expense", Expenses.INTEREST_PAID),
            new Entry("60500", "Legal and professional fees", Expenses.LEGAL_AND_PROFESSIONAL_FEES),
            new Entry("60600", "Office and administrative expenses", Expenses.OFFICE_GENERAL_ADMINISTRATIVE_EXPENSES),
            new Entry("60700", "Payroll expenses", Expenses.PAYROLL_EXPENSES),
            new Entry("60800", "Rent", Expenses.RENT_OR_LEASE_OF_BUILDINGS),
            new Entry("60900", "Repairs and maintenance", Expenses.REPAIR_AND_MAINTENANCE),
            new Entry("61000", "Software subscriptions", Expenses.SOFTWARE_SUBSCRIPTIONS),
            new Entry("61100", "Supplies and materials", Expenses.SUPPLIES_AND_MATERIALS),
            new Entry("61200", "Taxes and licenses", Expenses.TAXES_PAID),
            new Entry("61300", "Telephone and internet", Expenses.TELEPHONE_AND_INTERNET),
            new Entry("61400", "Travel", Expenses.TRAVEL),
            new Entry("61500", "Utilities", Expenses.UTILITIES),
            // Other income 80000-89999
            new Entry("80000", "Interest income", OtherIncome.INTEREST_EARNED),
            new Entry("80100", "Other income", OtherIncome.OTHER_MISCELLANEOUS_INCOME),
            // Other expense 90000-99999
            new Entry("90000", "Depreciation", OtherExpense.DEPRECIATION),
            new Entry("90100", "Foreign exchange gain or loss", OtherExpense.EXCHANGE_GAIN_OR_LOSS),
            new Entry("90200", "Other expenses", OtherExpense.OTHER_EXPENSES)
    );

    /** The default accounts, all in {@code currency}, not yet in a chart. */
    public static List<Account> accounts(FiatCurrency currency) {
        Objects.requireNonNull(currency, "currency");
        return ENTRIES.stream()
                .map(e -> Account.create(new AccountId(e.code()), e.detail(), e.name(), currency))
                .toList();
    }

    /** A new chart holding the default accounts, all in {@code currency}. */
    public static ChartOfAccounts create(FiatCurrency currency) {
        ChartOfAccounts chart = ChartOfAccounts.create(currency);
        accounts(currency).forEach(chart::add);
        return chart;
    }
}
