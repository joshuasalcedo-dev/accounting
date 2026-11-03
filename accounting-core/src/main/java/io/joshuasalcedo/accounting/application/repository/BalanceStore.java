package io.joshuasalcedo.accounting.application.repository;

import io.joshuasalcedo.accounting.domain.core.ledger.TaggedTotal;
import io.joshuasalcedo.accounting.domain.core.account.ChartOfAccountsId;
import io.joshuasalcedo.accounting.domain.core.ledger.DailyTotal;

import java.time.LocalDate;
import java.util.List;

/**
 * Port for the running totals behind every balance and report: what was posted to each account
 * on each day. Its size depends on days and accounts, not on how many entries there are, so
 * reports read it instead of every journal entry.
 *
 * <p>It is derived from the posted journal entries, which stay the record. {@link #add} runs in
 * the same transaction as each posting, so the two never disagree; if they ever do (an old
 * database, a change made around the library), rebuild it from the entries with {@link #replace}.
 */
public interface BalanceStore {

    /** Adds {@code totals} (e.g. one posted entry's) to what is stored for each account and day. */
    void add(ChartOfAccountsId chartId, List<DailyTotal> totals);

    /** Every stored total of the books dated on or before {@code upTo}, oldest first. */
    List<DailyTotal> totalsUpTo(ChartOfAccountsId chartId, LocalDate upTo);

    /** Throws away the books' stored totals and stores {@code totals} instead. */
    void replace(ChartOfAccountsId chartId, List<DailyTotal> totals);

    /** Adds {@code totals} to what is stored for each tag, account and day. */
    void addTagged(ChartOfAccountsId chartId, List<TaggedTotal> totals);

    /**
     * The stored totals of one tag key dated on or before {@code upTo}: of one value, or of every
     * value of the key when {@code value} is null.
     */
    List<TaggedTotal> taggedTotalsUpTo(ChartOfAccountsId chartId, String key, String value, LocalDate upTo);

    /** Every stored tagged total of the books; for checking and rebuilding. */
    List<TaggedTotal> allTaggedTotals(ChartOfAccountsId chartId);

    /** Throws away the books' stored tagged totals and stores {@code totals} instead. */
    void replaceTagged(ChartOfAccountsId chartId, List<TaggedTotal> totals);
}
