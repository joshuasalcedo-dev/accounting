package io.joshuasalcedo.accounting.domain.core.report;

import io.joshuasalcedo.accounting.domain.core.money.FiatCurrency;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Where cash came from and went over a period, by activity. Closing cash = opening cash + the
 * net change from operating, investing and financing.
 *
 * @param from        the first day of the period
 * @param to          the last day of the period
 * @param currency    the currency of every amount
 * @param openingCash cash and cash equivalents at the start of the period
 * @param items       the cash movements; positive = cash in, negative = cash out
 */
public record CashFlowStatement(LocalDate from, LocalDate to, FiatCurrency currency, BigDecimal openingCash,
                                List<Item> items) implements Report {

    public enum Activity {
        OPERATING("Operating activities"),
        INVESTING("Investing activities"),
        FINANCING("Financing activities"),
        /** Not an activity: the revaluation of foreign-currency cash (IAS 7.28), shown on its own. */
        EXCHANGE_DIFFERENCES("Effect of exchange rate changes on cash");

        private final String displayName;

        Activity(String displayName) { this.displayName = displayName; }

        public String displayName() { return displayName; }
    }

    /**
     * One cash movement, e.g. "Cash received from customers" or "Purchase of equipment".
     *
     * @param activity the activity it belongs to
     * @param label    what it was
     * @param amount   positive = cash in, negative = cash out
     */
    public record Item(Activity activity, String label, BigDecimal amount) {
        public Item {
            Objects.requireNonNull(activity, "activity");
            Objects.requireNonNull(label, "label");
            Objects.requireNonNull(amount, "amount");
        }
    }

    public CashFlowStatement {
        Objects.requireNonNull(from, "from");
        Objects.requireNonNull(to, "to");
        Objects.requireNonNull(currency, "currency");
        Objects.requireNonNull(openingCash, "openingCash");
        ReportChecks.requirePeriod(from, to);
        items = List.copyOf(Objects.requireNonNull(items, "items"));
    }

    @Override
    public ReportType type() { return ReportType.CASH_FLOW; }

    @Override
    public Optional<LocalDate> start() { return Optional.of(from); }

    @Override
    public LocalDate end() { return to; }

    public List<Item> items(Activity activity) {
        return items.stream().filter(i -> i.activity() == activity).toList();
    }

    /** Net cash from one activity. */
    public BigDecimal net(Activity activity) {
        return items(activity).stream().map(Item::amount).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    public BigDecimal netChange() {
        return items.stream().map(Item::amount).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    public BigDecimal closingCash() {
        return openingCash.add(netChange());
    }

    @Override
    public List<ReportLine> lines() {
        List<ReportLine> lines = new ArrayList<>();
        for (Activity activity : Activity.values()) {
            if (activity == Activity.EXCHANGE_DIFFERENCES) {
                if (!items(activity).isEmpty()) {
                    lines.add(ReportLine.subtotal(activity.displayName(), net(activity), 0));
                }
                continue;
            }
            lines.add(ReportLine.header(activity.displayName(), 0));
            items(activity).forEach(i -> lines.add(ReportLine.subtotal(i.label(), i.amount(), 1)));
            lines.add(ReportLine.subtotal("Net cash from " + activity.displayName().toLowerCase(), net(activity), 0));
        }
        lines.add(ReportLine.total("Net change in cash", netChange()));
        lines.add(ReportLine.total("Cash at beginning of period", openingCash));
        lines.add(ReportLine.total("Cash at end of period", closingCash()));
        return lines;
    }
}
