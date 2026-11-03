package io.joshuasalcedo.accounting.domain.core.report;

import io.joshuasalcedo.accounting.domain.core.account.AccountType;

import java.math.BigDecimal;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

/**
 * The accounts of one account type within a report, e.g. all Current assets, with their total.
 *
 * @param type     the account type
 * @param balances the balances of the accounts of that type, sorted by account id
 */
public record ReportSection(AccountType type, List<AccountBalance> balances) {

    public ReportSection {
        Objects.requireNonNull(type, "type");
        balances = Objects.requireNonNull(balances, "balances").stream()
                .sorted(Comparator.comparing(b -> b.account().id().value()))
                .toList();
        for (AccountBalance b : balances) {
            if (b.account().type() != type) {
                throw new IllegalArgumentException("Account " + b.account() + " is "
                        + b.account().type().displayName() + ", not " + type.displayName());
            }
        }
    }

    /** The section total; contra accounts are subtracted. */
    public BigDecimal total() {
        return balances.stream().map(AccountBalance::amountForCategory).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    public boolean isEmpty() {
        return balances.isEmpty();
    }

    /** Groups balances into one section per account type, in {@link AccountType} order. */
    static List<ReportSection> byType(List<AccountBalance> balances, List<AccountType> types) {
        return types.stream()
                .map(t -> new ReportSection(t, balances.stream().filter(b -> b.account().type() == t).toList()))
                .filter(s -> !s.isEmpty())
                .toList();
    }

    static BigDecimal total(List<ReportSection> sections) {
        return sections.stream().map(ReportSection::total).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    /** The lines for this section: a header, one line per account, and a subtotal. */
    List<ReportLine> lines(int level) {
        var lines = new java.util.ArrayList<ReportLine>();
        lines.add(ReportLine.header(type.displayName(), level));
        balances.forEach(b -> lines.add(ReportLine.account(b.account(), b.amountForCategory(), level + 1)));
        lines.add(ReportLine.subtotal("Total " + type.displayName(), total(), level));
        return lines;
    }
}
