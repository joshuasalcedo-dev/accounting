package io.joshuasalcedo.accounting.domain.bank.service;

import io.joshuasalcedo.accounting.domain.bank.entity.BankAccountId;

/**
 * Asks: was a line with this import key already imported into this bank account? The application
 * answers it, e.g. with {@code bankTransactionRepository::existsByImportKey}.
 */
@FunctionalInterface
public interface ImportedKeys {

    boolean existsByImportKey(BankAccountId bankAccountId, String importKey);

    /** For a bank account with nothing imported yet. */
    static ImportedKeys none() {
        return (bankAccountId, importKey) -> false;
    }
}
