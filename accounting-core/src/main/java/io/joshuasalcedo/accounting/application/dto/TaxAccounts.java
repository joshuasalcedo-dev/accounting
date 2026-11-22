package io.joshuasalcedo.accounting.application.dto;

import io.joshuasalcedo.accounting.domain.core.account.AccountId;

import java.util.Optional;

/**
 * Where VAT is kept in the books: input VAT on bills (claimable: an asset) and output VAT on invoices (owed: a
 * liability). Either may be null when the business does not deal in it; a bill or invoice that carries VAT then needs
 * its account given when it is posted.
 */
public record TaxAccounts(AccountId inputVat, AccountId outputVat) {

    public static TaxAccounts none() {
        return new TaxAccounts(null, null);
    }

    public Optional<AccountId> inputVatAccount() {
        return Optional.ofNullable(inputVat);
    }

    public Optional<AccountId> outputVatAccount() {
        return Optional.ofNullable(outputVat);
    }
}
