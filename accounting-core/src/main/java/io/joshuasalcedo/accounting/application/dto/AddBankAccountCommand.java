package io.joshuasalcedo.accounting.application.dto;

import io.joshuasalcedo.accounting.domain.core.account.AccountId;

import java.util.Objects;

/**
 * Links a real bank, e-wallet or card account to a ledger account already in the chart, e.g.
 * 10200 Cash in bank. Only the last four digits of the number are kept.
 *
 * @param ledgerAccountId the cash or credit card account it is the real-world side of
 * @param branch          may be null
 */
public record AddBankAccountCommand(AccountId ledgerAccountId, String bankName, String branch,
                                    String accountHolder, String lastFourDigits) {

    public AddBankAccountCommand {
        Objects.requireNonNull(ledgerAccountId, "ledgerAccountId");
    }
}
