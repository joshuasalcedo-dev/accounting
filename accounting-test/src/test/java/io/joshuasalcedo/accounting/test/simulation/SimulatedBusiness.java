package io.joshuasalcedo.accounting.test.simulation;

import io.joshuasalcedo.accounting.application.AccountingPorts;
import io.joshuasalcedo.accounting.application.AccountingService;
import io.joshuasalcedo.accounting.application.ReportingService;
import io.joshuasalcedo.accounting.application.dto.AddBankAccountCommand;
import io.joshuasalcedo.accounting.application.dto.BalanceCheck;
import io.joshuasalcedo.accounting.application.dto.ReviewItem;
import io.joshuasalcedo.accounting.domain.bank.entity.BankAccount;
import io.joshuasalcedo.accounting.domain.bank.entity.BankTransaction;
import io.joshuasalcedo.accounting.domain.bank.reconciliation.Reconciliation;
import io.joshuasalcedo.accounting.domain.bank.review.ImportResult;
import io.joshuasalcedo.accounting.domain.bank.review.Reviewed;
import io.joshuasalcedo.accounting.domain.bank.rule.AutoAcceptPolicy;
import io.joshuasalcedo.accounting.domain.bank.rule.AutoAddScope;
import io.joshuasalcedo.accounting.domain.bank.rule.EntryTemplate;
import io.joshuasalcedo.accounting.domain.bank.rule.ImportRule;
import io.joshuasalcedo.accounting.domain.bank.rule.RuleAction;
import io.joshuasalcedo.accounting.domain.bank.rule.RuleCondition;
import io.joshuasalcedo.accounting.domain.bank.statement.BankStatement;
import io.joshuasalcedo.accounting.domain.bank.statement.StatementLine;
import io.joshuasalcedo.accounting.domain.core.account.Account;
import io.joshuasalcedo.accounting.domain.core.account.AccountId;
import io.joshuasalcedo.accounting.domain.core.account.AccountType;
import io.joshuasalcedo.accounting.domain.core.account.ChartOfAccounts;
import io.joshuasalcedo.accounting.domain.core.account.DetailType;
import io.joshuasalcedo.accounting.domain.core.journal.JournalEntryId;
import io.joshuasalcedo.accounting.domain.core.money.Currency;
import io.joshuasalcedo.accounting.domain.core.money.ExchangeRate;
import io.joshuasalcedo.accounting.domain.core.money.ExchangeRates;
import io.joshuasalcedo.accounting.domain.core.report.GeneralLedger;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDate;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.SplittableRandom;

import static io.joshuasalcedo.accounting.domain.core.money.FiatCurrency.PHP;
import static io.joshuasalcedo.accounting.domain.core.money.FiatCurrency.USD;

/**
 * A small business living through its bank feeds, day by day, used to check the books and time
 * the library. Everything comes from one seed, so the same seed always makes the same books.
 *
 * <p>Three bank accounts: BDO in pesos, GCash, and a dollar account. Every day each one sends a
 * statement; the business imports it, lets its rules add what they can, and a "bookkeeper"
 * handles the rest the way a person would (owner money to equity, customer payments to sales,
 * transfers between its own accounts, the owner's personal spending to drawings). At every month end each
 * bank account is reconciled to its statement balance and the books are checked; then the month
 * is closed, or at December the year.
 */
final class SimulatedBusiness {

    // starter accounts of the general template
    static final AccountId CASH_IN_BANK = new AccountId("10200");
    static final AccountId USD_SAVINGS = new AccountId("10300");
    static final AccountId GCASH = new AccountId("10400");
    static final AccountId OWNERS_EQUITY = new AccountId("30000");
    static final AccountId OWNERS_DRAWINGS = new AccountId("30100");
    static final AccountId RETAINED_EARNINGS = new AccountId("30300");
    static final AccountId SALES = new AccountId("40000");
    static final AccountId BANK_CHARGES = new AccountId("60100");
    static final AccountId OFFICE = new AccountId("60600");
    static final AccountId PAYROLL = new AccountId("60700");
    static final AccountId RENT = new AccountId("60800");
    static final AccountId SOFTWARE = new AccountId("61000");
    static final AccountId SUPPLIES = new AccountId("61100");
    static final AccountId TELEPHONE = new AccountId("61300");
    static final AccountId TRAVEL = new AccountId("61400");
    static final AccountId UTILITIES = new AccountId("61500");

    /** What one run produced. */
    record Result(long transactions, int months, String fingerprint, String report) {
    }

    private final AccountingPorts ports;
    private final AccountingService accounting;
    private final ReportingService reporting;
    private final SimClock clock;
    private final SplittableRandom random;
    private final LocalDate start;
    private final long target;
    private final int perDay;
    private final Benchmark bench = new Benchmark();

    private ChartOfAccounts chart;
    private BankAccount bdo;
    private BankAccount gcash;
    private BankAccount dollars;
    private final Map<BankAccount, BigDecimal> balances = new LinkedHashMap<>();
    private final Map<BankAccount, Integer> references = new HashMap<>();
    private final Map<String, JournalEntryId> transfers = new HashMap<>();
    private long transactions;
    private int months;

    SimulatedBusiness(AccountingPorts ports, SimClock clock, long seed, LocalDate start, long transactions, int years) {
        this.ports = ports;
        this.accounting = new AccountingService(ports);
        this.reporting = new ReportingService(ports);
        this.clock = clock;
        this.random = new SplittableRandom(seed);
        this.start = start;
        this.target = transactions;
        this.perDay = (int) Math.max(6, transactions / (365L * years));
    }

    /** The day's rate, moving smoothly so it is the same every run. */
    static ExchangeRates rates() {
        return (from, to, date) -> {
            BigDecimal usd = BigDecimal.valueOf(5500 + (date.getDayOfYear() * 7L) % 300, 2); // 55.00 to 57.99
            if (from.equals(USD) && to.equals(PHP)) {
                return Optional.of(new ExchangeRate(USD, PHP, usd, date));
            }
            if (from.equals(PHP) && to.equals(USD)) {
                return Optional.of(new ExchangeRate(PHP, USD, BigDecimal.ONE.divide(usd, 10, RoundingMode.HALF_EVEN), date));
            }
            return Optional.empty();
        };
    }

    Result run() {
        setUp();
        LocalDate day = start;
        while (transactions < target) {
            clock.moveTo(day);
            LocalDate today = day;
            Map<BankAccount, List<StatementLine>> statements = bench.time("generate", () -> statementsFor(today));
            statements.forEach((bank, lines) -> bench.time("import", () -> importStatement(bank, today, lines)));
            for (BankAccount bank : statements.keySet()) {
                bench.time("auto-review", () -> accounting.autoReview(bank.id(), AutoAcceptPolicy.atLeast("0.9"), AutoAddScope.DEFAULT));
            }
            for (BankAccount bank : List.of(bdo, dollars, gcash)) { // transfers start at BDO, so book it before GCash
                bench.time("bookkeeper", () -> bookkeep(bank));
            }
            if (day.equals(day.with(TemporalAdjusters.lastDayOfMonth()))) {
                monthEnd(day);
            }
            day = day.plusDays(1);
        }
        LocalDate end = day.minusDays(1);
        BalanceCheck balances = bench.time("balance store check", () -> reporting.verifyBalances(chart.id()));
        if (!balances.isCorrect()) {
            throw new AssertionError("The balance store disagrees with the entries: " + balances.differences());
        }
        return new Result(transactions, months, fingerprint(end), finalReport(end));
    }

    // ---- set up

    private void setUp() {
        clock.moveTo(start);
        chart = bench.time("set up", () -> accounting.createChartOfAccounts(PHP, true));
        bench.time("set up", () -> {
            accounting.enableCurrency(chart.id(), USD);
            bdo = accounting.addBankAccount(chart.id(), new AddBankAccountCommand(CASH_IN_BANK, "BDO", "Makati", "Sim Business", "1234"));
            gcash = accounting.openBankAccount(chart.id(), null,
                    Account.create(GCASH, DetailType.CashAndCashEquivalents.E_WALLET, "GCash", PHP), "GCash", null, "Sim Business", "0917");
            dollars = accounting.openBankAccount(chart.id(), null,
                    Account.create(USD_SAVINGS, DetailType.CashAndCashEquivalents.SAVINGS, "USD Savings", USD), "BDO Dollar", "Makati", "Sim Business", "5678");
            rule("Ride hailing", "grab", TRAVEL, true);
            rule("Electricity", "meralco", UTILITIES, true);
            rule("Internet", "pldt", TELEPHONE, true);
            rule("Bank fees", "service fee", BANK_CHARGES, true);
            rule("Wire fees", "wire fee", BANK_CHARGES, true);
            rule("Platform payouts", "payout", SALES, true);
            rule("Cloud", "aws", SOFTWARE, true);
            rule("Office rent", "rent", RENT, true);
            rule("Payroll", "salary", PAYROLL, true);
            rule("GCash payments", "gcash pay", SUPPLIES, true);
            rule("Online shopping", "shopee", SUPPLIES, false); // a person confirms these
            return null;
        });
        for (BankAccount bank : List.of(bdo, gcash, dollars)) {
            balances.put(bank, BigDecimal.ZERO.setScale(2));
        }
    }

    private void rule(String name, String contains, AccountId to, boolean autoAdd) {
        accounting.createRule(chart.id(), new ImportRule.Definition(name, Set.of(), ImportRule.Direction.BOTH,
                ImportRule.MatchMode.ALL, List.of(new RuleCondition.DescriptionContains(contains)),
                RuleAction.Categorize.to(to), autoAdd), 10);
    }

    // ---- the day's statements

    private Map<BankAccount, List<StatementLine>> statementsFor(LocalDate day) {
        Map<BankAccount, List<StatementLine>> lines = new LinkedHashMap<>();
        lines.put(bdo, new ArrayList<>());
        lines.put(gcash, new ArrayList<>());
        lines.put(dollars, new ArrayList<>());
        if (day.equals(start)) {
            add(lines, bdo, day, "OWNER CAPITAL", cents(5_000_000_00L, 5_000_000_00L));
        }
        if (day.getDayOfMonth() == 1) {
            add(lines, bdo, day, "RENT OFFICE " + day.getMonth(), cents(-45_000_00L, -45_000_00L));
            add(lines, bdo, day, "MERALCO BILL", cents(-6_000_00L, -15_000_00L));
            add(lines, bdo, day, "PLDT FIBER", cents(-2_699_00L, -2_699_00L));
            add(lines, dollars, day, "WIRE FEE", cents(-25_00L, -25_00L));
        }
        if (day.getDayOfMonth() == 15 || day.equals(day.with(TemporalAdjusters.lastDayOfMonth()))) {
            add(lines, bdo, day, "SALARY BATCH", cents(-80_000_00L, -120_000_00L));
        }
        for (int i = 0; i < perDay && transactions + count(lines) < target; i++) {
            int pick = random.nextInt(100);
            if (pick < 18) {
                add(lines, bdo, day, "PLATFORM PAYOUT", cents(3_000_00L, 40_000_00L));
            } else if (pick < 34) {
                add(lines, bdo, day, "GRAB RIDE", cents(-150_00L, -900_00L));
            } else if (pick < 42) {
                add(lines, bdo, day, "SHOPEE ORDER", cents(-200_00L, -5_000_00L));
            } else if (pick < 46) {
                add(lines, bdo, day, "AWS EMEA", cents(-1_000_00L, -9_000_00L));
            } else if (pick < 54) {
                add(lines, bdo, day, "SERVICE FEE", cents(-15_00L, -50_00L));
            } else if (pick < 64) {
                add(lines, bdo, day, "INSTAPAY FROM CUSTOMER", cents(1_000_00L, 25_000_00L));
            } else if (pick < 72) {
                add(lines, bdo, day, "POS STORE " + random.nextInt(1, 40), cents(-100_00L, -3_000_00L));
            } else if (pick < 75) {
                String ref = "TRF-" + (transactions + count(lines));
                BigDecimal amount = cents(1_000_00L, 10_000_00L);
                add(lines, bdo, day, "TRANSFER TO GCASH " + ref, amount.negate());
                add(lines, gcash, day, "CASH IN FROM BDO " + ref, amount);
            } else if (pick < 90) {
                add(lines, gcash, day, "GCASH PAY MERCHANT", cents(-50_00L, -1_500_00L));
            } else if (pick < 95) {
                add(lines, dollars, day, "WIRE IN CLIENT", cents(200_00L, 3_000_00L));
            } else {
                add(lines, bdo, day, "PERSONAL PURCHASE", cents(-100_00L, -2_000_00L));
            }
        }
        lines.values().removeIf(List::isEmpty);
        return lines;
    }

    private void add(Map<BankAccount, List<StatementLine>> lines, BankAccount bank, LocalDate day, String description,
                     BigDecimal amount) {
        BigDecimal balance = balances.get(bank).add(amount);
        balances.put(bank, balance);
        int ref = references.merge(bank, 1, Integer::sum);
        lines.get(bank).add(new StatementLine(day, amount, description, bank.lastFourDigits() + "-" + ref)
                .withRunningBalance(balance));
    }

    private BigDecimal cents(long from, long to) {
        long low = Math.min(from, to);
        long high = Math.max(from, to);
        long value = low == high ? low : random.nextLong(low, high + 1);
        return BigDecimal.valueOf(value, 2);
    }

    private static int count(Map<BankAccount, List<StatementLine>> lines) {
        return lines.values().stream().mapToInt(List::size).sum();
    }

    private void importStatement(BankAccount bank, LocalDate day, List<StatementLine> lines) {
        BigDecimal closing = lines.getLast().balanceAfter().orElseThrow();
        BigDecimal opening = lines.getFirst().balanceAfter().orElseThrow().subtract(lines.getFirst().amount());
        Currency currency = bank.equals(dollars) ? USD : PHP;
        ImportResult result = accounting.importStatement(bank.id(),
                new BankStatement("Simulated " + bank.bankName(), currency, day, day, opening, closing, lines));
        if (result.hasProblems()) {
            throw new IllegalStateException("Statement of " + day + " was refused: " + result.problems());
        }
        transactions += result.imported().size();
    }

    // ---- what a person does with what the rules left

    private void bookkeep(BankAccount bank) {
        for (ReviewItem item : reporting.reviewQueue(bank.id())) {
            BankTransaction t = item.transaction();
            String d = t.description();
            if (item.suggestion().isPresent()) {
                accounting.acceptSuggestion(t.id(), item.suggestion().get());
            } else if (d.startsWith("OWNER CAPITAL")) {
                accounting.addTransaction(t.id(), EntryTemplate.to(OWNERS_EQUITY));
            } else if (d.startsWith("INSTAPAY FROM CUSTOMER") || d.startsWith("WIRE IN CLIENT")) {
                accounting.addTransaction(t.id(), EntryTemplate.to(SALES));
            } else if (d.startsWith("TRANSFER TO GCASH")) {
                Reviewed done = accounting.transfer(t.id(), gcash.id());
                transfers.put(d.substring(d.lastIndexOf(' ') + 1), done.entry().orElseThrow().id());
            } else if (d.startsWith("CASH IN FROM BDO")) {
                accounting.matchTransaction(t.id(), transfers.remove(d.substring(d.lastIndexOf(' ') + 1)));
            } else if (d.startsWith("PERSONAL")) {
                // the money really left the bank, so it is booked (to the owner), never excluded
                accounting.addTransaction(t.id(), EntryTemplate.to(OWNERS_DRAWINGS));
            } else {
                accounting.addTransaction(t.id(), EntryTemplate.to(OFFICE));
            }
        }
    }

    // ---- month end

    private void monthEnd(LocalDate monthEnd) {
        months++;
        for (BankAccount bank : List.of(bdo, gcash, dollars)) {
            bench.time("reconcile", () -> {
                Reconciliation r = accounting.startReconciliation(bank.id(), monthEnd, balances.get(bank));
                accounting.autoClear(r.id());
                accounting.completeReconciliation(r.id());
            });
        }
        bench.time("month-end checks", () -> check(monthEnd));
        if (monthEnd.getMonthValue() == 12) {
            bench.time("close year", () -> accounting.closeYear(chart.id(), monthEnd, RETAINED_EARNINGS));
        } else {
            bench.time("close month", () -> accounting.closeBooksThrough(chart.id(), monthEnd));
        }
    }

    /** What must hold at every month end; fails the run otherwise. */
    private void check(LocalDate monthEnd) {
        LocalDate monthStart = monthEnd.withDayOfMonth(1);
        require(reporting.trialBalance(chart.id(), monthEnd).isBalanced(), "trial balance", monthEnd);
        require(reporting.balanceSheet(chart.id(), monthEnd).isBalanced(), "balance sheet", monthEnd);
        require(reporting.balance(chart.id(), CASH_IN_BANK, monthEnd).compareTo(balances.get(bdo)) == 0, "BDO balance", monthEnd);
        require(reporting.balance(chart.id(), GCASH, monthEnd).compareTo(balances.get(gcash)) == 0, "GCash balance", monthEnd);
        require(reporting.foreignBalance(chart.id(), USD_SAVINGS, monthEnd).compareTo(balances.get(dollars)) == 0,
                "USD balance", monthEnd);
        BigDecimal cash = reporting.chartOfAccounts(chart.id()).accounts().stream()
                .filter(a -> a.type() == AccountType.CASH_AND_CASH_EQUIVALENTS)
                .map(a -> reporting.balance(chart.id(), a.id(), monthEnd))
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        require(reporting.cashFlowStatement(chart.id(), monthStart, monthEnd).closingCash().compareTo(cash) == 0,
                "cash flow closing cash", monthEnd);
        require(reporting.reviewQueue(bdo.id()).isEmpty() && reporting.reviewQueue(gcash.id()).isEmpty()
                && reporting.reviewQueue(dollars.id()).isEmpty(), "nothing left to review", monthEnd);
    }

    private static void require(boolean holds, String what, LocalDate day) {
        if (!holds) {
            throw new AssertionError(what + " does not hold at " + day);
        }
    }

    // ---- results

    /** A hash of every posting in the books: the same seed must give the same hash. */
    private String fingerprint(LocalDate end) {
        GeneralLedger ledger = reporting.generalLedger(chart.id(), start, end);
        StringBuilder all = new StringBuilder();
        for (GeneralLedger.AccountActivity account : ledger.accounts()) {
            for (GeneralLedger.Posting p : account.postings()) {
                all.append(account.account().id().value()).append(p.entryId().value()).append(p.side())
                        .append(p.amount().stripTrailingZeros().toPlainString()).append('\n');
            }
        }
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(all.toString().getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private String finalReport(LocalDate end) {
        LocalDate yearStart = end.withDayOfYear(1);
        bench.time("report: trial balance", () -> reporting.trialBalance(chart.id(), end));
        bench.time("report: balance sheet", () -> reporting.balanceSheet(chart.id(), end));
        bench.time("report: income statement YTD", () -> reporting.incomeStatement(chart.id(), yearStart, end));
        bench.time("report: cash flow YTD", () -> reporting.cashFlowStatement(chart.id(), yearStart, end));
        bench.time("report: general ledger YTD", () -> reporting.generalLedger(chart.id(), yearStart, end));
        Map<String, Object> facts = new LinkedHashMap<>();
        facts.put("bank transactions", transactions);
        facts.put("months simulated", months);
        facts.put("period", start + " to " + end);
        facts.put("transactions per day", perDay);
        return bench.report("Accounting simulation", facts);
    }
}
