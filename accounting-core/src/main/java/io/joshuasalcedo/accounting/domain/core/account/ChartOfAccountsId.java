package io.joshuasalcedo.accounting.domain.core.account;

import java.util.Objects;
import java.util.UUID;

public record ChartOfAccountsId(UUID value) {
    public ChartOfAccountsId {
        Objects.requireNonNull(value, "value");
    }

    public static ChartOfAccountsId newId() {
        return new ChartOfAccountsId(UUID.randomUUID());
    }
}
