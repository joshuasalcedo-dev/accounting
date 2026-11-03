package io.joshuasalcedo.accounting.domain.core.report;

import io.joshuasalcedo.accounting.domain.core.money.FiatCurrency;
import io.joshuasalcedo.accounting.domain.Side;
import io.joshuasalcedo.accounting.domain.core.account.Account;
import io.joshuasalcedo.accounting.domain.core.journal.JournalEntryId;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Every posting to every account over a period, with each account's opening and closing balance.
 *
 * @param from     the first day of the period
 * @param to       the last day of the period
 * @param currency the currency of every amount
 * @param accounts the activity of each account
 */
public record GeneralLedger(LocalDate from, LocalDate to, FiatCurrency currency, List<AccountActivity> accounts)
        implements Report {

    /**
     * One posting to an account.
     *
     * @param date        the journal entry's date
     * @param entryId     the journal entry it came from
     * @param description the journal entry's description
     * @param side        debit or credit
     * @param amount      the amount; always positive
     */
    public record Posting(LocalDate date, JournalEntryId entryId, String description, Side side, BigDecimal amount) {
        public Posting {
            Objects.requireNonNull(date, "date");
            Objects.requireNonNull(entryId, "entryId");
            Objects.requireNonNull(description, "description");
            Objects.requireNonNull(side, "side");
            Objects.requireNonNull(amount, "amount");
            if (amount.signum() <= 0) {
                throw new IllegalArgumentException("Posting amount must be positive: " + amount);
            }
        }
    }

    /**
     * One account's activity over the period. Balances are on the account's normal side.
     *
     * @param account        the account
     * @param openingBalance the balance at the start of the period
     * @param postings       the postings in the period, in date order
     */
    public record AccountActivity(Account account, BigDecimal openingBalance, List<Posting> postings) {
        public AccountActivity {
            Objects.requireNonNull(account, "account");
            Objects.requireNonNull(openingBalance, "openingBalance");
            postings = Objects.requireNonNull(postings, "postings").stream()
                    .sorted(java.util.Comparator.comparing(Posting::date))
                    .toList();
        }

        /** How one posting moves the balance: up on the account's normal side, down on the other. */
        public BigDecimal effect(Posting posting) {
            return posting.side() == account.normalSide() ? posting.amount() : posting.amount().negate();
        }

        public BigDecimal closingBalance() {
            return postings.stream().map(this::effect).reduce(openingBalance, BigDecimal::add);
        }
    }

    public GeneralLedger {
        Objects.requireNonNull(from, "from");
        Objects.requireNonNull(to, "to");
        Objects.requireNonNull(currency, "currency");
        ReportChecks.requirePeriod(from, to);
        accounts = List.copyOf(Objects.requireNonNull(accounts, "accounts"));
        ReportChecks.requireAccounts("General Ledger", accounts.stream().map(AccountActivity::account).toList(),
                null);
        for (AccountActivity a : accounts) {
            for (Posting p : a.postings()) {
                if (p.date().isBefore(from) || p.date().isAfter(to)) {
                    throw new IllegalArgumentException("Posting on " + p.date() + " to " + a.account()
                            + " is outside " + from + " to " + to);
                }
            }
        }
    }

    @Override
    public ReportType type() { return ReportType.GENERAL_LEDGER; }

    @Override
    public Optional<LocalDate> start() { return Optional.of(from); }

    @Override
    public LocalDate end() { return to; }

    /** Each posting is shown with the running balance after it. */
    @Override
    public List<ReportLine> lines() {
        List<ReportLine> lines = new ArrayList<>();
        for (AccountActivity a : accounts) {
            lines.add(ReportLine.header(a.account().id() + " " + a.account().name(), 0));
            lines.add(ReportLine.subtotal("Opening balance", a.openingBalance(), 1));
            BigDecimal running = a.openingBalance();
            for (Posting p : a.postings()) {
                running = running.add(a.effect(p));
                lines.add(ReportLine.subtotal(p.date() + " " + p.side().displayName() + " " + p.amount()
                        + " - " + p.description(), running, 1));
            }
            lines.add(ReportLine.subtotal("Closing balance", a.closingBalance(), 0));
        }
        return lines;
    }
}
