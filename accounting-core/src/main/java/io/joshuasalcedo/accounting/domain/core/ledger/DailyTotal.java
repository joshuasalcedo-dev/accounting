package io.joshuasalcedo.accounting.domain.core.ledger;

import io.joshuasalcedo.accounting.domain.Side;
import io.joshuasalcedo.accounting.domain.core.account.AccountId;
import io.joshuasalcedo.accounting.domain.core.journal.ForeignAmount;
import io.joshuasalcedo.accounting.domain.core.journal.JournalEntry;
import io.joshuasalcedo.accounting.domain.core.journal.JournalLine;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Everything posted to one account on one day, added up. Every balance and every balance-based
 * report can be worked out from these totals alone, so a store of them answers reports without
 * reading the entries, however many there are.
 *
 * <p>The debit and credit totals are in the base currency and include everything. The rest say
 * which parts of them were special, because some reports treat those differently:
 *
 * @param foreignDebit      debits in the account's own currency (zero for a base-currency account)
 * @param foreignCredit     credits in the account's own currency
 * @param closingDebit      the part of {@code debit} from year-end closing entries
 * @param closingCredit     the part of {@code credit} from year-end closing entries
 * @param revaluationDebit  the part of {@code debit} that only revalued a foreign balance
 * @param revaluationCredit the part of {@code credit} that only revalued a foreign balance
 */
public record DailyTotal(AccountId accountId, LocalDate date, BigDecimal debit, BigDecimal credit,
                         BigDecimal foreignDebit, BigDecimal foreignCredit,
                         BigDecimal closingDebit, BigDecimal closingCredit,
                         BigDecimal revaluationDebit, BigDecimal revaluationCredit) {

    public DailyTotal {
        Objects.requireNonNull(accountId, "accountId");
        Objects.requireNonNull(date, "date");
        Objects.requireNonNull(debit, "debit");
        Objects.requireNonNull(credit, "credit");
        Objects.requireNonNull(foreignDebit, "foreignDebit");
        Objects.requireNonNull(foreignCredit, "foreignCredit");
        Objects.requireNonNull(closingDebit, "closingDebit");
        Objects.requireNonNull(closingCredit, "closingCredit");
        Objects.requireNonNull(revaluationDebit, "revaluationDebit");
        Objects.requireNonNull(revaluationCredit, "revaluationCredit");
    }

    /** Nothing posted. */
    public static DailyTotal zero(AccountId accountId, LocalDate date) {
        BigDecimal z = BigDecimal.ZERO;
        return new DailyTotal(accountId, date, z, z, z, z, z, z, z, z);
    }

    /** What one posted entry adds, one total per account it touches. */
    public static List<DailyTotal> of(JournalEntry entry) {
        Objects.requireNonNull(entry, "entry");
        Map<AccountId, DailyTotal> byAccount = new LinkedHashMap<>();
        for (JournalLine line : entry.lines()) {
            byAccount.merge(line.accountId(), one(line.accountId(), entry.date(), line.side(), line.amount(), line.foreign(),
                    entry.isClosing()), DailyTotal::plus);
        }
        return List.copyOf(byAccount.values());
    }

    /** The totals of {@code postings}, one per account and day, oldest first. */
    public static List<DailyTotal> of(Collection<LedgerPosting> postings) {
        Map<String, DailyTotal> byKey = new LinkedHashMap<>();
        for (LedgerPosting p : postings) {
            byKey.merge(p.accountId().value() + "|" + p.date(),
                    one(p.accountId(), p.date(), p.side(), p.amount(), p.foreign(), p.isClosing()), DailyTotal::plus);
        }
        return sorted(byKey.values());
    }

    /** Adds up totals of the same account and day, e.g. from several entries. */
    public static List<DailyTotal> combine(Collection<DailyTotal> totals) {
        Map<String, DailyTotal> byKey = new LinkedHashMap<>();
        for (DailyTotal t : totals) {
            byKey.merge(t.accountId().value() + "|" + t.date(), t, DailyTotal::plus);
        }
        return sorted(byKey.values());
    }

    public DailyTotal plus(DailyTotal other) {
        if (!accountId.equals(other.accountId) || !date.equals(other.date)) {
            throw new IllegalArgumentException("Only totals of the same account and day add up");
        }
        return new DailyTotal(accountId, date, debit.add(other.debit), credit.add(other.credit),
                foreignDebit.add(other.foreignDebit), foreignCredit.add(other.foreignCredit),
                closingDebit.add(other.closingDebit), closingCredit.add(other.closingCredit),
                revaluationDebit.add(other.revaluationDebit), revaluationCredit.add(other.revaluationCredit));
    }

    /** Whether two totals are the same amounts, whatever their scale (100 and 100.00 are equal). */
    public boolean sameAs(DailyTotal other) {
        return accountId.equals(other.accountId) && date.equals(other.date)
                && debit.compareTo(other.debit) == 0 && credit.compareTo(other.credit) == 0
                && foreignDebit.compareTo(other.foreignDebit) == 0 && foreignCredit.compareTo(other.foreignCredit) == 0
                && closingDebit.compareTo(other.closingDebit) == 0 && closingCredit.compareTo(other.closingCredit) == 0
                && revaluationDebit.compareTo(other.revaluationDebit) == 0
                && revaluationCredit.compareTo(other.revaluationCredit) == 0;
    }

    /** What one journal line adds. */
    static DailyTotal ofLine(AccountId accountId, LocalDate date, Side side, BigDecimal amount, ForeignAmount foreign,
                             boolean closing) {
        return one(accountId, date, side, amount, foreign, closing);
    }

    private static DailyTotal one(AccountId accountId, LocalDate date, Side side, BigDecimal amount, ForeignAmount foreign,
                                  boolean closing) {
        BigDecimal z = BigDecimal.ZERO;
        BigDecimal own = foreign == null ? z : foreign.amount();
        BigDecimal revaluation = foreign != null && foreign.isRevaluation() ? amount : z;
        BigDecimal closed = closing ? amount : z;
        return side == Side.DEBIT
                ? new DailyTotal(accountId, date, amount, z, own, z, closed, z, revaluation, z)
                : new DailyTotal(accountId, date, z, amount, z, own, z, closed, z, revaluation);
    }

    private static List<DailyTotal> sorted(Collection<DailyTotal> totals) {
        List<DailyTotal> list = new ArrayList<>(totals);
        list.sort(Comparator.comparing(DailyTotal::date).thenComparing(t -> t.accountId().value()));
        return List.copyOf(list);
    }
}
