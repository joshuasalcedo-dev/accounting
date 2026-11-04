"""Generates DetailType.java from account-detail-types.csv.

Run from anywhere:  python docs/generate_detail_types.py

To add or change a detail type, edit the CSV and run this again. The "Source" column says
whether a row came from QuickBooks or was added here. Rows are grouped by "Account type",
which must be one of the types in TYPES below.
"""
import csv
import re
import sys
from pathlib import Path

HERE = Path(__file__).resolve().parent
csv_path = Path(sys.argv[1]) if len(sys.argv) > 1 else HERE / "account-detail-types.csv"
out_dir = Path(sys.argv[2]) if len(sys.argv) > 2 else (
    HERE.parent / "accounting-core/src/main/java/io/joshuasalcedo/accounting/domain/core/account")
PKG = "io.joshuasalcedo.accounting.domain.core.account"

# account type label -> (AccountType constant, nested enum name)
TYPES = {
    "Accounts receivable (A/R)": ("ACCOUNTS_RECEIVABLE", "AccountsReceivable"),
    "Current assets":            ("CURRENT_ASSETS", "CurrentAssets"),
    "Cash and cash equivalents": ("CASH_AND_CASH_EQUIVALENTS", "CashAndCashEquivalents"),
    "Fixed assets":              ("FIXED_ASSETS", "FixedAssets"),
    "Non-current assets":        ("NON_CURRENT_ASSETS", "NonCurrentAssets"),
    "Accounts payable (A/P)":    ("ACCOUNTS_PAYABLE", "AccountsPayable"),
    "Credit card":               ("CREDIT_CARD", "CreditCard"),
    "Current liabilities":       ("CURRENT_LIABILITIES", "CurrentLiabilities"),
    "Non-current liabilities":   ("NON_CURRENT_LIABILITIES", "NonCurrentLiabilities"),
    "Owner's equity":            ("OWNERS_EQUITY", "OwnersEquity"),
    "Income":                    ("INCOME", "Income"),
    "Other income":              ("OTHER_INCOME", "OtherIncome"),
    "Cost of Sales":             ("COST_OF_SALES", "CostOfSales"),
    "Expenses":                  ("EXPENSES", "Expenses"),
    "Other expense":             ("OTHER_EXPENSE", "OtherExpense"),
}

# details that grow on the opposite side of their category
CONTRA = {
    "Allowance for bad debts", "Accumulated depletion",
    "Accumulated depreciation on property, plant and equipment",
    "Accumulated amortisation of non-current assets",
    "Dividend disbursed", "Partner distributions", "Treasury shares",
    "Discounts/Refunds given", "Loss of disposal of assets",
    "Unrealised loss on securities, net of tax",
    "Platform fees on agent sales", "Principal's share",
}

# typos in the QuickBooks template
FIX = {
    "Loans to offiicers": "Loans to officers",
    "Divident disbursed": "Dividend disbursed",
    "Loss of discountinued operations, net of tax": "Loss of discontinued operations, net of tax",
    "Furnitures and fixtures": "Furniture and fixtures",
}

groups = {t: [] for t in TYPES}
for line_no, row in enumerate(csv.DictReader(open(csv_path, encoding="utf-8-sig")), start=2):
    if row["Account type"] not in TYPES:
        sys.exit(f"{csv_path}:{line_no}: unknown account type {row['Account type']!r}")
    groups[row["Account type"]].append(FIX.get(row["Detail type"], row["Detail type"]))


def constant(name):
    return re.sub(r"[^A-Za-z0-9]+", "_", name.replace("'", "")).strip("_").upper()


def jstr(s):
    return '"' + s.replace("\\", "\\\\").replace('"', '\\"') + '"'


out = [
    f"package {PKG};",
    "",
    "/**",
    " * The fixed detail of an account, as in QuickBooks: the finest classification, such as Cash on",
    " * hand or Rent or lease of buildings. Each {@link AccountType} has its own enum of details here.",
    " *",
    " * <p>Generated from docs/account-detail-types.csv by docs/generate_detail_types.py;",
    " * edit the CSV and run the script, not this file.",
    " */",
    "public sealed interface DetailType {",
    "",
    "    String name();",
    "",
    "    String displayName();",
    "",
    "    AccountType type();",
    "",
    "    /**",
    "     * Whether this detail works against its category, like Accumulated depreciation (an asset",
    "     * that grows with credits) or Partner distributions (equity that grows with debits).",
    "     */",
    "    boolean contra();",
    "",
    "    default AccountCategory category() {",
    "        return type().category();",
    "    }",
    "",
]
for label, (tconst, nested) in TYPES.items():
    names = groups[label]
    consts = [constant(n) for n in names]
    assert len(set(consts)) == len(consts), f"duplicate constant in {label}"
    out.append(f"    /** Details of {label}. */")
    out.append(f"    enum {nested} implements DetailType {{")
    entries = [f"        {c}({jstr(n)}" + (", true" if n in CONTRA else "") + ")" for n, c in zip(names, consts)]
    out.append(",\n".join(entries) + ";")
    out += [
        "",
        "        private final String displayName;",
        "        private final boolean contra;",
        "",
        f"        {nested}(String displayName) {{ this(displayName, false); }}",
        "",
        f"        {nested}(String displayName, boolean contra) {{",
        "            this.displayName = displayName;",
        "            this.contra = contra;",
        "        }",
        "",
        "        @Override public String displayName() { return displayName; }",
        "        @Override public boolean contra() { return contra; }",
        f"        @Override public AccountType type() {{ return AccountType.{tconst}; }}",
        "    }",
        "",
    ]
out.append("}")

with open(f"{out_dir}/DetailType.java", "w", encoding="utf-8", newline="\r\n") as f:
    f.write("\n".join(out) + "\n")
print({label: len(g) for label, g in groups.items()}, sum(map(len, groups.values())))
