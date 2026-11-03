package io.joshuasalcedo.accounting.domain.bank;

import io.joshuasalcedo.accounting.domain.DomainClock;
import io.joshuasalcedo.accounting.domain.CreatedEvent;
import io.joshuasalcedo.accounting.domain.DomainEvent;
import io.joshuasalcedo.accounting.domain.UpdatedEvent;
import io.joshuasalcedo.accounting.domain.bank.entity.BankAccount;
import io.joshuasalcedo.accounting.domain.bank.entity.BankAccountId;

import java.time.Instant;
import java.util.Objects;

/** Events about bank accounts. */
public sealed interface BankAccountEvent extends DomainEvent {

    BankAccountId id();

    /** A bank account was created and linked to its ledger account. */
    record BankAccountCreated(BankAccountId id, BankAccount.Snapshot snapshot, Instant occurredAt)
            implements BankAccountEvent, CreatedEvent<BankAccountId, BankAccount.Snapshot> {

        public BankAccountCreated {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(snapshot, "snapshot");
            Objects.requireNonNull(occurredAt, "occurredAt");
        }

        public static BankAccountCreated of(BankAccount bankAccount) {
            return new BankAccountCreated(bankAccount.id(), bankAccount.snapshot(), DomainClock.now());
        }
    }

    /** A bank account's details changed; {@code snapshot} is how it looks after the change. */
    record BankAccountUpdated(BankAccountId id, BankAccount.Snapshot snapshot, Instant occurredAt)
            implements BankAccountEvent, UpdatedEvent<BankAccountId, BankAccount.Snapshot> {

        public BankAccountUpdated {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(snapshot, "snapshot");
            Objects.requireNonNull(occurredAt, "occurredAt");
        }

        public static BankAccountUpdated of(BankAccount bankAccount) {
            return new BankAccountUpdated(bankAccount.id(), bankAccount.snapshot(), DomainClock.now());
        }
    }
}
