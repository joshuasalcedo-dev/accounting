package io.joshuasalcedo.accounting.domain.bank.rule;

import io.joshuasalcedo.accounting.domain.core.account.AccountId;

import java.util.Objects;

/** What an import rule does with a matching bank transaction. */
public sealed interface RuleAction {

    /** Books the transaction using {@code template}: which accounts, what share each. */
    record Categorize(EntryTemplate template) implements RuleAction {
        public Categorize {
            Objects.requireNonNull(template, "template");
        }

        /** Everything to one account. */
        public static Categorize to(AccountId accountId) {
            return new Categorize(EntryTemplate.to(accountId));
        }
    }

    /** Leaves the transaction out of the books, e.g. personal spending. */
    record Exclude(String reason) implements RuleAction {
        public Exclude {
            Objects.requireNonNull(reason, "reason");
            if (reason.isBlank()) {
                throw new IllegalArgumentException("A rule that excludes needs a reason");
            }
            reason = reason.strip();
        }
    }
}
