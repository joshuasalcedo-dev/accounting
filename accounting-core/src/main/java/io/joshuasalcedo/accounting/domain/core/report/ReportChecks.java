package io.joshuasalcedo.accounting.domain.core.report;

import io.joshuasalcedo.accounting.domain.core.account.Account;
import io.joshuasalcedo.accounting.domain.core.account.AccountCategory;

import java.time.LocalDate;
import java.util.List;
import java.util.Set;

/** Checks shared by the standard reports. */
final class ReportChecks {

    private ReportChecks() {
    }

    /**
     * Checks every account is, if given, in one of {@code categories}. Accounts may be kept in any
     * currency: report amounts are always in the report's currency.
     */
    static void requireAccounts(String report, List<Account> accounts, Set<AccountCategory> categories) {
        for (Account a : accounts) {
            if (categories != null && !categories.contains(a.category())) {
                throw new IllegalArgumentException(report + " cannot include " + a.category().singular()
                        + " account " + a);
            }
        }
    }

    static void requirePeriod(LocalDate from, LocalDate to) {
        if (from.isAfter(to)) {
            throw new IllegalArgumentException("Period starts " + from + ", after it ends " + to);
        }
    }
}
