package io.joshuasalcedo.accounting.domain.bank.service;

import io.joshuasalcedo.accounting.domain.bank.BankAccountEvent;
import io.joshuasalcedo.accounting.domain.bank.BankAccountEventPublisher;
import io.joshuasalcedo.accounting.domain.bank.BankAccountRepository;
import io.joshuasalcedo.accounting.domain.bank.entity.BankAccount;
import io.joshuasalcedo.accounting.domain.bank.entity.BankAccountId;
import io.joshuasalcedo.accounting.domain.core.account.Account;
import io.joshuasalcedo.accounting.domain.core.account.AccountId;
import io.joshuasalcedo.accounting.domain.core.account.AccountType;
import io.joshuasalcedo.accounting.domain.core.account.ChartOfAccounts;
import io.joshuasalcedo.accounting.domain.core.account.ChartOfAccountsEventPublisher;
import io.joshuasalcedo.accounting.domain.core.account.ChartOfAccountsId;
import io.joshuasalcedo.accounting.domain.core.account.ChartOfAccountsRepository;
import io.joshuasalcedo.accounting.domain.core.account.DetailType;

import java.util.Objects;
import java.util.Set;

/**
 * Creates bank accounts and links them to ledger accounts. It checks the ledger account before
 * linking: it must be in the chart, active, a bank or credit card account (not cash on hand),
 * and not already linked to another bank account.
 *
 * <p>Every change is saved first, then its events are published.
 */
public final class BankAccountService {

    /** The account types a bank account can be linked to. */
    public static final Set<AccountType> LINKABLE_TYPES =
            Set.of(AccountType.CASH_AND_CASH_EQUIVALENTS, AccountType.CREDIT_CARD);

    private final ChartOfAccountsRepository charts;
    private final ChartOfAccountsEventPublisher chartEvents;
    private final BankAccountRepository bankAccounts;
    private final BankAccountEventPublisher bankAccountEvents;

    public BankAccountService(ChartOfAccountsRepository charts, ChartOfAccountsEventPublisher chartEvents,
                              BankAccountRepository bankAccounts, BankAccountEventPublisher bankAccountEvents) {
        this.charts = Objects.requireNonNull(charts, "charts");
        this.chartEvents = Objects.requireNonNull(chartEvents, "chartEvents");
        this.bankAccounts = Objects.requireNonNull(bankAccounts, "bankAccounts");
        this.bankAccountEvents = Objects.requireNonNull(bankAccountEvents, "bankAccountEvents");
    }

    /**
     * Creates a bank account for a ledger account that already exists.
     *
     * @param branch         the branch; may be null
     * @param lastFourDigits the last four digits of the real account or card number
     * @return the saved bank account
     * @throws IllegalArgumentException if the chart or account does not exist, the account is the
     *                                  wrong type or inactive, or a field is invalid
     * @throws IllegalStateException    if the account already has a bank account
     */
    public BankAccount create(ChartOfAccountsId chartId, AccountId accountId, String bankName,
                              String branch, String accountHolder, String lastFourDigits) {
        ChartOfAccounts chart = requireChart(chartId);
        Account account = chart.find(Objects.requireNonNull(accountId, "accountId"))
                .orElseThrow(() -> new IllegalArgumentException("Account " + accountId + " is not in the chart"));
        requireLinkable(account);
        requireNotLinked(chartId, account);

        BankAccount bankAccount = BankAccount.create(chartId, accountId, bankName, branch, accountHolder, lastFourDigits);
        save(bankAccount);
        return bankAccount;
    }

    /**
     * Opens a bank account in one step: adds its new ledger account to the chart, then creates the
     * bank account linked to it. Nothing is changed if any check fails.
     *
     * @param parentId      the ledger account to put it under, e.g. 10200 Cash in bank; null for top level
     * @param ledgerAccount the new ledger account, e.g. 10210 "BDO Savings" with detail Savings in PHP
     * @param branch        the branch; may be null
     * @return the saved bank account
     * @throws IllegalArgumentException if the chart or parent does not exist, the new account is the
     *                                  wrong type, its id is taken, or a field is invalid
     */
    public BankAccount openBankAccount(ChartOfAccountsId chartId, AccountId parentId, Account ledgerAccount,
                                       String bankName, String branch, String accountHolder, String lastFourDigits) {
        ChartOfAccounts chart = requireChart(chartId);
        Objects.requireNonNull(ledgerAccount, "ledgerAccount");
        requireLinkable(ledgerAccount);
        // build the bank account first, so invalid bank details stop us before the chart changes
        BankAccount bankAccount = BankAccount.create(chartId, ledgerAccount.id(), bankName, branch,
                accountHolder, lastFourDigits);

        if (parentId == null) {
            chart.add(ledgerAccount);
        } else {
            chart.addUnder(parentId, ledgerAccount);
        }
        charts.save(chart);
        chartEvents.publishAll(chart.pullEvents());

        save(bankAccount);
        return bankAccount;
    }

    /**
     * Changes a bank account's details, saves it and publishes {@code BankAccountUpdated}. Does
     * nothing, and publishes nothing, if the details are the same.
     *
     * @param branch the new branch, or null to clear it
     * @return the bank account after the change
     * @throws IllegalArgumentException if the bank account does not exist or a field is invalid
     */
    public BankAccount updateDetails(BankAccountId id, String bankName, String branch, String accountHolder) {
        Objects.requireNonNull(id, "id");
        BankAccount bankAccount = bankAccounts.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Bank account " + id.value() + " does not exist"));
        BankAccount.Snapshot before = bankAccount.snapshot();

        bankAccount.changeDetails(bankName, branch, accountHolder);

        if (!bankAccount.snapshot().equals(before)) {
            bankAccounts.save(bankAccount);
            bankAccountEvents.publish(BankAccountEvent.BankAccountUpdated.of(bankAccount));
        }
        return bankAccount;
    }

    /** The ledger account behind {@code bankAccount}: its currency, name, type and status. */
    public Account ledgerAccount(BankAccount bankAccount) {
        Objects.requireNonNull(bankAccount, "bankAccount");
        return requireChart(bankAccount.chartId()).find(bankAccount.accountId())
                .orElseThrow(() -> new IllegalStateException("Ledger account " + bankAccount.accountId()
                        + " of " + bankAccount + " is no longer in the chart"));
    }

    /**
     * Checks {@code account} can have a bank account: active, and a bank or credit card account
     * other than cash on hand.
     *
     * @throws IllegalArgumentException if it cannot
     */
    public static void requireLinkable(Account account) {
        Objects.requireNonNull(account, "account");
        if (!LINKABLE_TYPES.contains(account.type())) {
            throw new IllegalArgumentException("Account " + account + " is " + account.type().displayName()
                    + "; a bank account links only to Cash and cash equivalents or Credit card accounts");
        }
        if (account.detailType() == DetailType.CashAndCashEquivalents.CASH_ON_HAND) {
            throw new IllegalArgumentException("Account " + account + " is cash on hand, not a bank account");
        }
        if (!account.isActive()) {
            throw new IllegalArgumentException("Account " + account + " is inactive");
        }
    }

    private void requireNotLinked(ChartOfAccountsId chartId, Account account) {
        bankAccounts.findByAccount(chartId, account.id()).ifPresent(existing -> {
            throw new IllegalStateException("Account " + account + " is already linked to " + existing);
        });
    }

    private void save(BankAccount bankAccount) {
        bankAccounts.save(bankAccount);
        bankAccountEvents.publish(BankAccountEvent.BankAccountCreated.of(bankAccount));
    }

    private ChartOfAccounts requireChart(ChartOfAccountsId chartId) {
        Objects.requireNonNull(chartId, "chartId");
        return charts.findById(chartId)
                .orElseThrow(() -> new IllegalArgumentException("Chart of accounts " + chartId.value() + " does not exist"));
    }
}
