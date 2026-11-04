package io.joshuasalcedo.accounting.domain.core.account;

/**
 * The fixed detail of an account, as in QuickBooks: the finest classification, such as Cash on
 * hand or Rent or lease of buildings. Each {@link AccountType} has its own enum of details here.
 *
 * <p>Generated from docs/account-detail-types.csv by docs/generate_detail_types.py;
 * edit the CSV and run the script, not this file.
 */
public sealed interface DetailType {

    String name();

    String displayName();

    AccountType type();

    /**
     * Whether this detail works against its category, like Accumulated depreciation (an asset
     * that grows with credits) or Partner distributions (equity that grows with debits).
     */
    boolean contra();

    default AccountCategory category() {
        return type().category();
    }

    /** Details of Accounts receivable (A/R). */
    enum AccountsReceivable implements DetailType {
        ACCOUNTS_RECEIVABLE_A_R("Accounts receivable (A/R)");

        private final String displayName;
        private final boolean contra;

        AccountsReceivable(String displayName) { this(displayName, false); }

        AccountsReceivable(String displayName, boolean contra) {
            this.displayName = displayName;
            this.contra = contra;
        }

        @Override public String displayName() { return displayName; }
        @Override public boolean contra() { return contra; }
        @Override public AccountType type() { return AccountType.ACCOUNTS_RECEIVABLE; }
    }

    /** Details of Current assets. */
    enum CurrentAssets implements DetailType {
        ACCOUNTS_RECEIVABLE("Accounts receivable"),
        ALLOWANCE_FOR_BAD_DEBTS("Allowance for bad debts", true),
        ASSETS_AVAILABLE_FOR_SALE("Assets available for sale"),
        DEVELOPMENT_COSTS("Development costs"),
        EMPLOYEE_CASH_ADVANCES("Employee cash advances"),
        INVENTORY("Inventory"),
        INVESTMENTS_OTHER("Investments - other"),
        LOANS_TO_OFFICERS("Loans to officers"),
        LOANS_TO_OTHERS("Loans to others"),
        LOANS_TO_SHAREHOLDERS("Loans to shareholders"),
        OTHER_CURRENT_ASSETS("Other current assets"),
        PREPAID_EXPENSES("Prepaid expenses"),
        RETAINAGE("Retainage"),
        UNDEPOSITED_FUNDS("Undeposited funds"),
        PAYMENT_PROCESSOR_BALANCES("Payment processor balances"),
        FUNDS_HELD_BY_PLATFORMS("Funds held by platforms"),
        INPUT_VAT("Input VAT"),
        UNBILLED_REVENUE("Unbilled revenue");

        private final String displayName;
        private final boolean contra;

        CurrentAssets(String displayName) { this(displayName, false); }

        CurrentAssets(String displayName, boolean contra) {
            this.displayName = displayName;
            this.contra = contra;
        }

        @Override public String displayName() { return displayName; }
        @Override public boolean contra() { return contra; }
        @Override public AccountType type() { return AccountType.CURRENT_ASSETS; }
    }

    /** Details of Cash and cash equivalents. */
    enum CashAndCashEquivalents implements DetailType {
        CASH_AND_CASH_EQUIVALENTS("Cash and cash equivalents"),
        CASH_ON_HAND("Cash on hand"),
        CLIENT_TRUST_ACCOUNT("Client trust account"),
        MONEY_MARKET("Money market"),
        RENTS_HELD_IN_TRUST("Rents held in trust"),
        SAVINGS("Savings"),
        TRANSACTION("Transaction"),
        E_WALLET("E-wallet");

        /** A real bank account (transaction, savings, money market, trust): its balance can never go below zero. */
        public boolean isBank() {
            return this == TRANSACTION || this == SAVINGS || this == MONEY_MARKET || this == CLIENT_TRUST_ACCOUNT
                    || this == RENTS_HELD_IN_TRUST;
        }

        private final String displayName;
        private final boolean contra;

        CashAndCashEquivalents(String displayName) { this(displayName, false); }

        CashAndCashEquivalents(String displayName, boolean contra) {
            this.displayName = displayName;
            this.contra = contra;
        }

        @Override public String displayName() { return displayName; }
        @Override public boolean contra() { return contra; }
        @Override public AccountType type() { return AccountType.CASH_AND_CASH_EQUIVALENTS; }
    }

    /** Details of Fixed assets. */
    enum FixedAssets implements DetailType {
        ACCUMULATED_DEPLETION("Accumulated depletion", true),
        ACCUMULATED_DEPRECIATION_ON_PROPERTY_PLANT_AND_EQUIPMENT("Accumulated depreciation on property, plant and equipment", true),
        BUILDINGS("Buildings"),
        DEPLETABLE_ASSETS("Depletable assets"),
        FURNITURE_AND_FIXTURES("Furniture and fixtures"),
        INTANGIBLE_ASSETS("Intangible assets"),
        LAND("Land"),
        LEASEHOLD_IMPROVEMENTS("Leasehold improvements"),
        MACHINERY_AND_EQUIPMENT("Machinery and equipment"),
        OTHER_FIXED_ASSETS("Other fixed assets"),
        VEHICLES("Vehicles");

        private final String displayName;
        private final boolean contra;

        FixedAssets(String displayName) { this(displayName, false); }

        FixedAssets(String displayName, boolean contra) {
            this.displayName = displayName;
            this.contra = contra;
        }

        @Override public String displayName() { return displayName; }
        @Override public boolean contra() { return contra; }
        @Override public AccountType type() { return AccountType.FIXED_ASSETS; }
    }

    /** Details of Non-current assets. */
    enum NonCurrentAssets implements DetailType {
        ACCUMULATED_AMORTISATION_OF_NON_CURRENT_ASSETS("Accumulated amortisation of non-current assets", true),
        ASSETS_HELD_FOR_SALE("Assets held for sale"),
        DEFERRED_TAX("Deferred tax"),
        GOODWILL("Goodwill"),
        INTANGIBLE_ASSETS("Intangible assets"),
        INVESTMENTS("Investments"),
        LEASE_BUYOUT("Lease buyout"),
        LICENCES("Licences"),
        LONG_TERM_INVESTMENTS("Long-term investments"),
        ORGANISATIONAL_COSTS("Organisational costs"),
        OTHER_NON_CURRENT_ASSETS("Other non-current assets"),
        SECURITY_DEPOSITS("Security deposits"),
        RIGHT_OF_USE_ASSETS("Right-of-use assets"),
        CAPITALISED_SOFTWARE("Capitalised software"),
        DIGITAL_ASSETS("Digital assets");

        private final String displayName;
        private final boolean contra;

        NonCurrentAssets(String displayName) { this(displayName, false); }

        NonCurrentAssets(String displayName, boolean contra) {
            this.displayName = displayName;
            this.contra = contra;
        }

        @Override public String displayName() { return displayName; }
        @Override public boolean contra() { return contra; }
        @Override public AccountType type() { return AccountType.NON_CURRENT_ASSETS; }
    }

    /** Details of Accounts payable (A/P). */
    enum AccountsPayable implements DetailType {
        ACCOUNTS_PAYABLE_A_P("Accounts payable (A/P)");

        private final String displayName;
        private final boolean contra;

        AccountsPayable(String displayName) { this(displayName, false); }

        AccountsPayable(String displayName, boolean contra) {
            this.displayName = displayName;
            this.contra = contra;
        }

        @Override public String displayName() { return displayName; }
        @Override public boolean contra() { return contra; }
        @Override public AccountType type() { return AccountType.ACCOUNTS_PAYABLE; }
    }

    /** Details of Credit card. */
    enum CreditCard implements DetailType {
        CREDIT_CARD("Credit card");

        private final String displayName;
        private final boolean contra;

        CreditCard(String displayName) { this(displayName, false); }

        CreditCard(String displayName, boolean contra) {
            this.displayName = displayName;
            this.contra = contra;
        }

        @Override public String displayName() { return displayName; }
        @Override public boolean contra() { return contra; }
        @Override public AccountType type() { return AccountType.CREDIT_CARD; }
    }

    /** Details of Current liabilities. */
    enum CurrentLiabilities implements DetailType {
        ACCRUED_LIABILITIES("Accrued liabilities"),
        BAS_PAYABLE("BAS payable"),
        CLIENT_TRUST_ACCOUNTS_LIABILITIES("Client trust accounts - liabilities"),
        CURRENT_LIABILITIES("Current liabilities"),
        CURRENT_TAX_LIABILITY("Current tax liability"),
        CURRENT_PORTION_OF_EMPLOYEE_BENEFITS_OBLIGATIONS("Current portion of employee benefits obligations"),
        CURRENT_PORTION_OF_OBLIGATIONS_UNDER_FINANCE_LEASES("Current portion of obligations under finance leases"),
        DIVIDENDS_PAYABLE("Dividends payable"),
        FEDERAL_INCOME_TAX_PAYABLE("Federal income tax payable"),
        INCOME_TAX_PAYABLE("Income tax payable"),
        INSURANCE_PAYABLE("Insurance payable"),
        LINE_OF_CREDIT("Line of credit"),
        LOAN_PAYABLE("Loan payable"),
        OTHER_CURRENT_LIABILITIES("Other current liabilities"),
        PAYROLL_CLEARING("Payroll clearing"),
        PAYROLL_LIABILITIES("Payroll liabilities"),
        PREPAID_EXPENSES_PAYABLE("Prepaid expenses payable"),
        RENTS_IN_TRUST_LIABILITY("Rents in trust - liability"),
        SHORT_TERM_BORROWINGS_FROM_RELATED_PARTIES("Short term borrowings from related parties"),
        SUNDRY_DEBTORS_AND_CREDITORS("Sundry debtors and creditors"),
        DEFERRED_REVENUE("Deferred revenue"),
        CUSTOMER_DEPOSITS("Customer deposits"),
        OUTPUT_VAT("Output VAT"),
        WITHHOLDING_TAX_PAYABLE("Withholding tax payable"),
        COMMISSIONS_PAYABLE("Commissions payable"),
        PAYOUTS_PAYABLE("Payouts payable"),
        GIFT_CARDS_AND_STORE_CREDIT("Gift cards and store credit");

        private final String displayName;
        private final boolean contra;

        CurrentLiabilities(String displayName) { this(displayName, false); }

        CurrentLiabilities(String displayName, boolean contra) {
            this.displayName = displayName;
            this.contra = contra;
        }

        @Override public String displayName() { return displayName; }
        @Override public boolean contra() { return contra; }
        @Override public AccountType type() { return AccountType.CURRENT_LIABILITIES; }
    }

    /** Details of Non-current liabilities. */
    enum NonCurrentLiabilities implements DetailType {
        ACCRUED_HOLIDAY_PAYABLE("Accrued holiday payable"),
        ACCRUED_NON_CURRENT_LIABILITIES("Accrued non-current liabilities"),
        BANK_LOANS("Bank loans"),
        DEBTS_RELATED_TO_PARTICIPATING_INTERESTS("Debts related to participating interests"),
        LIABILITIES_RELATED_TO_ASSETS_HELD_FOR_SALE("Liabilities related to assets held for sale"),
        LONG_TERM_BORROWINGS("Long term borrowings"),
        LONG_TERM_DEBT("Long-term debt"),
        NOTES_PAYABLE("Notes payable"),
        OTHER_NON_CURRENT_LIABILITIES("Other non-current liabilities"),
        SHAREHOLDER_NOTES_PAYABLE("Shareholder notes payable"),
        STAFF_AND_RELATED_ACCOUNTS("Staff and related accounts");

        private final String displayName;
        private final boolean contra;

        NonCurrentLiabilities(String displayName) { this(displayName, false); }

        NonCurrentLiabilities(String displayName, boolean contra) {
            this.displayName = displayName;
            this.contra = contra;
        }

        @Override public String displayName() { return displayName; }
        @Override public boolean contra() { return contra; }
        @Override public AccountType type() { return AccountType.NON_CURRENT_LIABILITIES; }
    }

    /** Details of Owner's equity. */
    enum OwnersEquity implements DetailType {
        ACCUMULATED_ADJUSTMENT("Accumulated adjustment"),
        DIVIDEND_DISBURSED("Dividend disbursed", true),
        EQUITY_IN_EARNINGS_OF_SUBSIDIARIES("Equity in earnings of subsidiaries"),
        OPENING_BALANCE_EQUITY("Opening balance equity"),
        ORDINARY_SHARES("Ordinary shares"),
        OTHER_COMPREHENSIVE_INCOME("Other comprehensive income"),
        OWNERS_EQUITY("Owner's equity"),
        PAID_IN_CAPITAL_OR_SURPLUS("Paid-in capital or surplus"),
        PARTNER_CONTRIBUTIONS("Partner contributions"),
        PARTNER_DISTRIBUTIONS("Partner distributions", true),
        PARTNERS_EQUITY("Partner's equity"),
        PREFERRED_SHARES("Preferred shares"),
        RETAINED_SHARES("Retained shares"),
        RETAINED_EARNINGS("Retained earnings"),
        SHARE_CAPITAL("Share capital"),
        TREASURY_SHARES("Treasury shares", true);

        private final String displayName;
        private final boolean contra;

        OwnersEquity(String displayName) { this(displayName, false); }

        OwnersEquity(String displayName, boolean contra) {
            this.displayName = displayName;
            this.contra = contra;
        }

        @Override public String displayName() { return displayName; }
        @Override public boolean contra() { return contra; }
        @Override public AccountType type() { return AccountType.OWNERS_EQUITY; }
    }

    /** Details of Income. */
    enum Income implements DetailType {
        DISCOUNTS_REFUNDS_GIVEN("Discounts/Refunds given", true),
        NON_PROFIT_INCOME("Non-profit income"),
        OPERATING_GRANTS("Operating grants"),
        OTHER_PRIMARY_INCOME("Other primary income"),
        OTHER_CURRENT_OPERATING_INCOME("Other current operating income"),
        OWN_WORK_CAPITALISED("Own work capitalised"),
        REVENUE_GENERAL("Revenue - general"),
        SALES_RETAIL("Sales - retail"),
        SALES_WHOLESALE("Sales - wholesale"),
        SALES_OF_PRODUCT_INCOME("Sales of product income"),
        SERVICE_FEE_INCOME("Service/Fee income"),
        UNAPPLIED_CASH_PAYMENT_INCOME("Unapplied cash payment income"),
        COMMISSION_INCOME("Commission income"),
        SUBSCRIPTION_REVENUE("Subscription revenue"),
        PLATFORM_AND_MARKETPLACE_SALES("Platform and marketplace sales"),
        AFFILIATE_AND_REFERRAL_INCOME("Affiliate and referral income"),
        LICENSING_AND_ROYALTY_INCOME("Licensing and royalty income"),
        ADVERTISING_AND_SPONSORSHIP_INCOME("Advertising and sponsorship income"),
        TIPS_AND_DONATIONS_RECEIVED("Tips and donations received"),
        RENTAL_INCOME("Rental income"),
        SALARY_AND_WAGES("Salary and wages"),
        GROSS_SALES_AS_AGENT("Gross sales as agent"),
        PLATFORM_FEES_ON_AGENT_SALES("Platform fees on agent sales", true),
        PRINCIPALS_SHARE("Principal's share", true);

        private final String displayName;
        private final boolean contra;

        Income(String displayName) { this(displayName, false); }

        Income(String displayName, boolean contra) {
            this.displayName = displayName;
            this.contra = contra;
        }

        @Override public String displayName() { return displayName; }
        @Override public boolean contra() { return contra; }
        @Override public AccountType type() { return AccountType.INCOME; }
    }

    /** Details of Other income. */
    enum OtherIncome implements DetailType {
        DIVIDEND_INCOME("Dividend income"),
        INTEREST_EARNED("Interest earned"),
        LOSS_OF_DISPOSAL_OF_ASSETS("Loss of disposal of assets", true),
        OTHER_INVESTMENT_INCOME("Other investment income"),
        OTHER_MISCELLANEOUS_INCOME("Other miscellaneous income"),
        OTHER_OPERATING_INCOME("Other operating income"),
        TAX_EXEMPT_INTEREST("Tax-exempt interest"),
        UNREALISED_LOSS_ON_SECURITIES_NET_OF_TAX("Unrealised loss on securities, net of tax", true);

        private final String displayName;
        private final boolean contra;

        OtherIncome(String displayName) { this(displayName, false); }

        OtherIncome(String displayName, boolean contra) {
            this.displayName = displayName;
            this.contra = contra;
        }

        @Override public String displayName() { return displayName; }
        @Override public boolean contra() { return contra; }
        @Override public AccountType type() { return AccountType.OTHER_INCOME; }
    }

    /** Details of Cost of Sales. */
    enum CostOfSales implements DetailType {
        COST_OF_SALES("Cost of sales"),
        COST_OF_LABOUR_COS("Cost of labour - COS"),
        EQUIPMENT_RENTAL_COS("Equipment rental - COS"),
        FREIGHT_AND_DELIVERY_COS("Freight and delivery - COS"),
        OTHER_COSTS_OF_SALES_COS("Other costs of sales - COS"),
        SHIPPING_FREIGHT_AND_DELIVERY_COS("Shipping, Freight and Delivery - COS"),
        SUPPLIES_AND_MATERIALS_COS("Supplies and materials - COS"),
        SALES_COMMISSIONS_COS("Sales commissions - COS"),
        PAYMENT_PROCESSING_FEES_COS("Payment processing fees - COS"),
        PLATFORM_AND_MARKETPLACE_FEES_COS("Platform and marketplace fees - COS"),
        HOSTING_AND_INFRASTRUCTURE_COS("Hosting and infrastructure - COS"),
        AI_AND_API_USAGE_COS("AI and API usage - COS"),
        CONTRACTOR_COSTS_COS("Contractor costs - COS"),
        REVENUE_SHARE_AND_PAYOUTS_COS("Revenue share and payouts - COS");

        private final String displayName;
        private final boolean contra;

        CostOfSales(String displayName) { this(displayName, false); }

        CostOfSales(String displayName, boolean contra) {
            this.displayName = displayName;
            this.contra = contra;
        }

        @Override public String displayName() { return displayName; }
        @Override public boolean contra() { return contra; }
        @Override public AccountType type() { return AccountType.COST_OF_SALES; }
    }

    /** Details of Expenses. */
    enum Expenses implements DetailType {
        ADVERTISING_PROMOTIONAL("Advertising/Promotional"),
        AMORTISATION_EXPENSE("Amortisation expense"),
        AUTO("Auto"),
        BAD_DEBTS("Bad debts"),
        BANK_CHARGES("Bank charges"),
        CHARITABLE_CONTRIBUTIONS("Charitable contributions"),
        COMMISSIONS_AND_FEES("Commissions and fees"),
        COST_OF_LABOUR("Cost of labour"),
        DISTRIBUTION_COSTS("Distribution costs"),
        DUES_AND_SUBSCRIPTIONS("Dues and subscriptions"),
        ENTERTAINMENT("Entertainment"),
        EQUIPMENT_RENTAL("Equipment rental"),
        EXTERNAL_SERVICES("External services"),
        FINANCE_COSTS("Finance costs"),
        INCOME_TAX_EXPENSE("Income tax expense"),
        INSURANCE("Insurance"),
        INTEREST_PAID("Interest paid"),
        LEGAL_AND_PROFESSIONAL_FEES("Legal and professional fees"),
        LOSS_OF_DISCONTINUED_OPERATIONS_NET_OF_TAX("Loss of discontinued operations, net of tax"),
        MANAGEMENT_COMPENSATION("Management compensation"),
        MEALS_AND_ENTERTAINMENT("Meals and entertainment"),
        OFFICE_GENERAL_ADMINISTRATIVE_EXPENSES("Office/General administrative expenses"),
        OTHER_MISCELLANEOUS_SERVICE_COST("Other miscellaneous service cost"),
        OTHER_CURRENT_OPERATING_CHARGES("Other current operating charges"),
        OTHER_EXTERNAL_SERVICES("Other external services"),
        OTHER_SELLING_EXPENSES("Other selling expenses"),
        PAYROLL_EXPENSES("Payroll expenses"),
        PROJECT_STUDIES_SURVEY_ASSESSMENTS("Project studies, survey, assessments"),
        PROMOTIONAL_MEALS("Promotional meals"),
        RENT_OR_LEASE_OF_BUILDINGS("Rent or lease of buildings"),
        REPAIR_AND_MAINTENANCE("Repair and maintenance"),
        SHIPPING_AND_DELIVERY_EXPENSE("Shipping and delivery expense"),
        SHIPPING_FREIGHT_AND_DELIVERY("Shipping, freight, and delivery"),
        STAFF_COSTS("Staff costs"),
        SUNDRY("Sundry"),
        SUPPLIES_AND_MATERIALS("Supplies and materials"),
        TAXES_PAID("Taxes paid"),
        TRAVEL("Travel"),
        TRAVEL_EXPENSES_GENERAL_AND_ADMIN_EXPENSES("Travel expenses - general and admin expenses"),
        TRAVEL_EXPENSES_SELLING_EXPENSES("Travel expenses - selling expenses"),
        TRAVEL_MEALS("Travel meals"),
        UNAPPLIED_CASH_BILL_PAYMENT_EXPENSE("Unapplied cash bill payment expense"),
        UTILITIES("Utilities"),
        SOFTWARE_SUBSCRIPTIONS("Software subscriptions"),
        AI_TOOLS_AND_API_USAGE("AI tools and API usage"),
        CLOUD_HOSTING_AND_INFRASTRUCTURE("Cloud hosting and infrastructure"),
        DOMAINS_AND_WEBSITES("Domains and websites"),
        TELEPHONE_AND_INTERNET("Telephone and internet"),
        CO_WORKING_AND_VIRTUAL_OFFICE("Co-working and virtual office"),
        CONTRACTORS_AND_FREELANCERS("Contractors and freelancers"),
        ONLINE_ADVERTISING("Online advertising"),
        INFLUENCER_MARKETING("Influencer marketing"),
        CONTENT_PRODUCTION("Content production"),
        MERCHANT_AND_PAYMENT_PROCESSING_FEES("Merchant and payment processing fees"),
        TRAINING_AND_EDUCATION("Training and education"),
        RECRUITMENT_AND_HIRING("Recruitment and hiring"),
        EMPLOYER_STATUTORY_CONTRIBUTIONS("Employer statutory contributions"),
        GROCERIES("Groceries"),
        DINING_OUT("Dining out"),
        HEALTHCARE("Healthcare"),
        PERSONAL_CARE("Personal care"),
        CLOTHING("Clothing"),
        HOUSEHOLD("Household");

        private final String displayName;
        private final boolean contra;

        Expenses(String displayName) { this(displayName, false); }

        Expenses(String displayName, boolean contra) {
            this.displayName = displayName;
            this.contra = contra;
        }

        @Override public String displayName() { return displayName; }
        @Override public boolean contra() { return contra; }
        @Override public AccountType type() { return AccountType.EXPENSES; }
    }

    /** Details of Other expense. */
    enum OtherExpense implements DetailType {
        AMORTISATION("Amortisation"),
        BAS_ROUNDOFF_GAIN_OR_LOSS("BAS roundoff gain or loss"),
        DEPRECIATION("Depreciation"),
        EXCHANGE_GAIN_OR_LOSS("Exchange gain or loss"),
        OTHER_EXPENSES("Other expenses"),
        PENALTIES_AND_SETTLEMENTS("Penalties and settlements"),
        RECONCILIATION_DISCREPANCIES("Reconciliation discrepancies");

        private final String displayName;
        private final boolean contra;

        OtherExpense(String displayName) { this(displayName, false); }

        OtherExpense(String displayName, boolean contra) {
            this.displayName = displayName;
            this.contra = contra;
        }

        @Override public String displayName() { return displayName; }
        @Override public boolean contra() { return contra; }
        @Override public AccountType type() { return AccountType.OTHER_EXPENSE; }
    }

}
