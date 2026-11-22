package io.joshuasalcedo.accounting.domain.liability.bill;

import io.joshuasalcedo.accounting.domain.CreatedEvent;
import io.joshuasalcedo.accounting.domain.DomainEvent;
import io.joshuasalcedo.accounting.domain.contact.vendor.VendorId;
import io.joshuasalcedo.accounting.domain.core.account.AccountId;
import io.joshuasalcedo.accounting.domain.core.account.ChartOfAccountsId;
import io.joshuasalcedo.accounting.domain.core.journal.Posting;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

/** Events about bills. */
public sealed interface BillEvent extends DomainEvent {
    BillId id();

    ChartOfAccountsId chartId();

    VendorId vendorId();

    /** A bill was entered: owed, but not in the books yet. */
    record BillEntered(BillId id, ChartOfAccountsId chartId, VendorId vendorId, Bill.Snapshot snapshot, Instant occurredAt)
            implements BillEvent, CreatedEvent<BillId, Bill.Snapshot> {
    }

    /** A bill was posted: its {@code posting} (expenses and input VAT owed to the vendor) is to be booked. */
    record BillPosted(BillId id, ChartOfAccountsId chartId, VendorId vendorId, String number, BigDecimal total,
                      Posting posting, Instant occurredAt) implements BillEvent {
    }

    /**
     * A payment was made on a bill, in part or in full: the bill's {@code Payment} is to be recorded and booked (what
     * was owed on the payable account, paid from {@code paidFrom}).
     *
     * @param payment  the payment's number on this bill, from 1
     * @param balance  what is still owed on the bill after it
     */
    record PaymentMade(BillId id, ChartOfAccountsId chartId, VendorId vendorId, String number, int payment, LocalDate date,
                    BigDecimal amount, AccountId paidFrom, AccountId payableAccount, BigDecimal balance, Instant occurredAt)
            implements BillEvent {
    }

    /** A bill was voided; {@code wasPosted} when its posting is to be reversed. */
    record BillVoided(BillId id, ChartOfAccountsId chartId, VendorId vendorId, String number, boolean wasPosted,
                      String reason, Instant occurredAt) implements BillEvent {
    }
}
