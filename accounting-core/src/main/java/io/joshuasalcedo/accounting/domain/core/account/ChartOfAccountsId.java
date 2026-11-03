package io.joshuasalcedo.accounting.domain.core.account;

import io.joshuasalcedo.accounting.domain.DomainIds;
import java.util.Objects;
import java.util.UUID;

public record ChartOfAccountsId(UUID value) {
    public ChartOfAccountsId {
        Objects.requireNonNull(value, "value");
    }

    public static ChartOfAccountsId newId() {
        return new ChartOfAccountsId(DomainIds.next());
    }
}
