# Accounting

A double-entry bookkeeping library for Java 25: chart of accounts, journal, ledger and financial
statements, bank feeds with import rules and review, and bank reconciliation. Multi-currency
(crypto included), IFRS-minded, and no runtime dependencies: only the JDK, plus your database's
JDBC driver.

It keeps money, not documents: products, invoices, inventory quantities, payroll and tax filing
belong to your application, which posts the journal entries they cause.

## Modules

| Module | What it is |
|---|---|
| `accounting-core` | The library: the domain and the services, behind ports. No database code; depends only on the JDK. |
| `accounting-persistence` | Where the books are kept: the JDBC repositories, the balance store and the schema (`AccountingStorage`). Needs `java.sql` and your database's driver. |
| `accounting-spring-boot-starter` | The books in a Spring Boot app: `AccountingService` and `ReportingService` on its `DataSource`, inside its transactions, set up from `accounting.*` properties; events as Spring events, after the commit. |
| `accounting-test` | Tests that use the library the way an application does (only what it exports), plus a simulation and benchmark. Not shipped. |

## Set up

```java
AccountingPorts ports = AccountingStorage.builder()
        .dataSource(pool)                 // or .url(jdbcUrl, user, password)
        .schema("accounting")             // its tables in their own schema; omit for the default
        .publisher(events)                // optional: receives every event after its change commits
        .rates(exchangeRates)             // optional: needed for foreign-currency accounts
        .connect();                       // creates any missing tables

AccountingService accounting = new AccountingService(ports);   // every change
ReportingService reporting = new ReportingService(ports);      // every read

ChartOfAccounts books = accounting.setUpBooks(new BusinessSetup(
        chartId,                          // fixed in your configuration, so every start finds the same books
        FiatCurrency.PHP,                 // the base currency; can never change
        "commission-agency",              // the starter chart: a folder in templates/accounts
        Set.of(FiatCurrency.USD)));       // other currencies to enable
```

`setUpBooks` is safe on every start: it creates the books the first time and afterwards only enables
newly configured currencies.

### Inside your application's transactions (Spring)

So that, for example, a sale and its journal entry commit or roll back together:

```java
AccountingPorts ports = AccountingStorage.builder()
        .applicationTransactions(new TransactionAwareDataSourceProxy(dataSource),
                work -> transactionTemplate.executeWithoutResult(status -> work.run()))
        .schema("accounting")
        .connect();
```

The library then never commits, rolls back or changes auto-commit itself. Give the `UnitOfWork` an
`afterCommit` that waits for your commit (Spring: `TransactionSynchronization.afterCommit`), so
events and the audit go out only once your transaction commits. Note that a refusal (a closed
period, an unbalanced entry) thrown inside your transaction marks it for rollback, as any exception
does in Spring; check what you can before calling, or call outside your own transaction.

### With properties

```properties
accounting.datasource.url=jdbc:postgresql://localhost:5432/app
accounting.datasource.username=app
accounting.datasource.password=secret
accounting.schema.name=accounting      # the tables' schema; empty for the default
accounting.schema.create=true          # create missing tables on start (default)
accounting.audit=log                   # every change to the audit logger at DEBUG (default), or none
```

`AccountingStorage.builder().properties(props)`, or `AccountingStorage.connect(publisher, rates)` to
read `accounting.properties` (from `-Daccounting.config`, the working directory, or the class path).
A system property overrides the file, so secrets can stay out of it.

## What it does

**Books** (`AccountingService`): set up books from an industry template; add accounts (with or
without choosing a code: `addAccount(books, name, detailType)`, `addSubAccount(books, parent, name)`),
rename, deactivate, reactivate, remove a never-used account; enable and disable currencies; post and
void journal entries (voiding is by reversal; reconciled entries, and entries a bank transaction
books, cannot be voided); revalue foreign balances; close a month; close and reopen a year (income
and expenses into retained earnings).

**Transactions from outside the bank feed:** `record(books, TransactionRecord)` books a sale on
credit, a bill, an accrual or a commission as one entry. Its key makes it safe to repeat: the same
key books nothing twice. A `PostingRecipe` keeps how a kind of transaction is always booked, so the
application only gives amounts:

```java
PostingRecipe earned = PostingRecipe.parse("commission-earned", "DEBIT 11100 commission; CREDIT 40300 commission");
accounting.record(books, earned.apply("commission-2026-01-acme", date, "January commission",
        Map.of("commission", new BigDecimal("1500.00")), Tag.of("principal", "acme")));
```

**Tags:** `key=value` labels on lines (`principal=acme`, `campaign=launch`), set per line or for a
whole entry. Reports give an account's balance per tag value, or an income statement and trial
balance for one tag value.

**Who did it:** `accounting.actingAs(user)` makes its changes on behalf of that user; every change
reaches the audit sink with who made it.

**Bank:** link bank accounts; import statements (checked against running balances, duplicates
skipped); import rules that suggest or add automatically within a policy and scope; review: add,
split, accept a suggestion, match to an existing entry, transfer between your own accounts (also
across currencies, with the exchange difference), exclude, reopen.

**Statements** can be imported for any account an outside party keeps and reports on: banks,
e-wallets and cards, platform and payment processor balances, crypto and brokerage accounts,
loans and credit lines (not cash on hand, income, expenses or equity). A card or loan statement
shows what you owe as positive; the library reads it that way and counts money in as positive, so
a card's reconciliation holds what you owe as a negative balance.

One bank line that covers several recorded payments (a batch deposit), or several bank lines that
settle one recorded amount, go through a clearing account, the usual way: record the payments to
Undeposited funds (12400), then add the bank line to Undeposited funds; it nets to zero as they
settle.

**Starting and running the books:** `recordOpeningBalances(books, date, balances)` brings in the
balances from before (the difference goes to Opening balance equity); `depreciate(books, schedule,
month)` books a month of a straight-line `DepreciationSchedule`; `ReportingService.budgetComparison`
sets a `Budget` against what happened. All of these are safe to repeat.

**Reconciliation:** start from a statement or by hand; auto-clear what came from the bank feed;
tick, untick; complete when the difference is zero, or book a small difference as an adjustment;
undo the latest. Completed reconciliations lock their entries.

**Reports** (`ReportingService`, values only; rendering is up to you): trial balance, income
statement, balance sheet, cash flow (indirect, with the exchange effect on cash), changes in equity,
general ledger, account activity, balances per tag, the journal and search by reference, review
queue with rule suggestions and matching rules, accounts available for a transaction,
reconciliation candidates.

Balances come from a store of daily totals per account, kept in the same transaction as each
posting, so reports stay fast however many entries there are. `ReportingService.verifyBalances`
checks the store against the entries and `AccountingService.rebuildBalances` rebuilds it.

## Starter charts

`accounting-core/src/main/resources/templates/accounts/` has one folder per industry, each with an
`industry.properties` (name, description, whether it includes `common.csv`) and an `accounts.csv`.
Adding an industry is adding a folder.

## Logging and audit

Logs go through `System.Logger` (logger `io.joshuasalcedo.accounting`), so they follow whatever
logging your application uses. Routine work is DEBUG; problems are WARNING or ERROR.

Every committed change is also handed to an `AuditSink` as an `AuditRecord` (who, what, when, and
its events) on a background thread that nobody waits for. The default writes it at DEBUG to
`io.joshuasalcedo.accounting.audit`; give the builder your own sink to keep it elsewhere. Close the
`AccountingService` on shutdown so the audit thread finishes its queue.

In Spring Boot, logs go to java.util.logging unless you add `slf4j-jdk-platform-logging`, which
sends `System.Logger` to SLF4J and Logback.

## Build and test

```
mvn test                    # all tests (core and storage on H2)
mvn test -Psimulation       # also the simulation and benchmark (slow)
```

The simulation runs a business through its bank feeds for years with fixed ids and a fixed seed,
checking the books at every month end. Size and database:
`-Dsimulation.transactions=1000000 -Dsimulation.db=postgres -Dsimulation.heap=8g`.
