package io.joshuasalcedo.accounting.domain.bank.service;

import io.joshuasalcedo.accounting.domain.bank.entity.BankAccount;
import io.joshuasalcedo.accounting.domain.core.account.Account;
import io.joshuasalcedo.accounting.domain.core.account.AccountId;
import io.joshuasalcedo.accounting.domain.core.account.AccountType;
import io.joshuasalcedo.accounting.domain.core.account.ChartOfAccounts;
import io.joshuasalcedo.accounting.domain.core.account.DetailType;

import java.util.Objects;
import java.util.Set;

/**
 * Creates bank accounts and links them to ledger accounts. It checks the ledger account first: it
 * must be in the chart, active, a bank, e-wallet or credit card account (not cash on hand), and
 * not already linked to another bank account.
 *
 * <p>It works only on the objects it is given and never loads or saves anything. The caller
 * passes the chart and a {@link LinkedBankAccount} lookup (e.g. the repository's
 * {@code findByAccount}), then saves what changed and publishes the recorded events.
 */
public final class BankAccountService {

    /** The account types a bank account can be linked to. */
    /**
     * The accounts an outside party keeps and sends statements for, so they can be linked and
     * imported: banks and e-wallets, cards, platform and payment processor balances, crypto and
     * brokerage, loans and credit lines. Never cash on hand (you count it yourself), income,
     * expenses or equity (what imported lines are booked to), or internal accounts.
     */
    public static final Set<DetailType> STATEMENT_DETAILS = Set.of(
            DetailType.CashAndCashEquivalents.CASH_AND_CASH_EQUIVALENTS, DetailType.CashAndCashEquivalents.SAVINGS,
            DetailType.CashAndCashEquivalents.TRANSACTION, DetailType.CashAndCashEquivalents.MONEY_MARKET,
            DetailType.CashAndCashEquivalents.E_WALLET, DetailType.CashAndCashEquivalents.CLIENT_TRUST_ACCOUNT,
            DetailType.CashAndCashEquivalents.RENTS_HELD_IN_TRUST,
            DetailType.CreditCard.CREDIT_CARD,
            DetailType.CurrentAssets.PAYMENT_PROCESSOR_BALANCES, DetailType.CurrentAssets.FUNDS_HELD_BY_PLATFORMS,
            DetailType.CurrentAssets.INVESTMENTS_OTHER,
            DetailType.NonCurrentAssets.DIGITAL_ASSETS, DetailType.NonCurrentAssets.INVESTMENTS,
            DetailType.NonCurrentAssets.LONG_TERM_INVESTMENTS,
            DetailType.CurrentLiabilities.LINE_OF_CREDIT, DetailType.CurrentLiabilities.LOAN_PAYABLE,
            DetailType.NonCurrentLiabilities.BANK_LOANS, DetailType.NonCurrentLiabilities.LONG_TERM_BORROWINGS,
            DetailType.NonCurrentLiabilities.LONG_TERM_DEBT, DetailType.NonCurrentLiabilities.NOTES_PAYABLE);

    /**
     * Creates a bank account for a ledger account already in {@code chart}.
     *
     * @param linked         finds a bank account already linked to a ledger account
     * @param branch         the branch; may be null
     * @param lastFourDigits the last four digits of the real account or card number
     * @return the new bank account, with {@code BankAccountCreated} recorded; save it
     * @throws IllegalArgumentException if the account is not in the chart, is the wrong type or
     *                                  inactive, or a field is invalid
     * @throws IllegalStateException    if the account already has a bank account
     */
    public BankAccount create(ChartOfAccounts chart, AccountId accountId, LinkedBankAccount linked,
                              String bankName, String branch, String accountHolder, String lastFourDigits) {
        Objects.requireNonNull(chart, "chart");
        Account account = chart.find(Objects.requireNonNull(accountId, "accountId"))
                .orElseThrow(() -> new IllegalArgumentException("Account " + accountId + " is not in the chart"));
        requireLinkable(account);
        requireNotLinked(chart, account.id(), linked);
        return BankAccount.create(chart.id(), accountId, bankName, branch, accountHolder, lastFourDigits);
    }

    /**
     * Opens a bank account in one step: adds its new ledger account to {@code chart}, then creates
     * the bank account linked to it. Nothing changes if any check fails.
     *
     * @param parentId      the ledger account to put it under, e.g. 10200 Cash in bank; null for top level
     * @param ledgerAccount the new ledger account, e.g. 10210 "BDO Savings" with detail Savings in PHP
     * @param linked        finds a bank account already linked to a ledger account
     * @param branch        the branch; may be null
     * @return the new bank account; save it and the chart, then publish both one's events
     * @throws IllegalArgumentException if the parent does not exist, the new account is the wrong
     *                                  type, its id is taken, or a field is invalid
     */
    public BankAccount openBankAccount(ChartOfAccounts chart, AccountId parentId, Account ledgerAccount,
                                       LinkedBankAccount linked, String bankName, String branch,
                                       String accountHolder, String lastFourDigits) {
        Objects.requireNonNull(chart, "chart");
        Objects.requireNonNull(ledgerAccount, "ledgerAccount");
        requireLinkable(ledgerAccount);
        requireNotLinked(chart, ledgerAccount.id(), linked);
        // build the bank account first, so invalid bank details stop us before the chart changes
        BankAccount bankAccount = BankAccount.create(chart.id(), ledgerAccount.id(), bankName, branch,
                accountHolder, lastFourDigits);
        if (parentId == null) {
            chart.add(ledgerAccount);
        } else {
            chart.addUnder(parentId, ledgerAccount);
        }
        return bankAccount;
    }

    /**
     * The ledger account behind {@code bankAccount}: its currency, name, type and status.
     *
     * @throws IllegalArgumentException if the bank account belongs to another chart
     * @throws IllegalStateException    if its ledger account is no longer in the chart
     */
    public Account ledgerAccount(ChartOfAccounts chart, BankAccount bankAccount) {
        Objects.requireNonNull(chart, "chart");
        Objects.requireNonNull(bankAccount, "bankAccount");
        if (!bankAccount.chartId().equals(chart.id())) {
            throw new IllegalArgumentException(bankAccount + " belongs to another set of books");
        }
        return chart.find(bankAccount.accountId())
                .orElseThrow(() -> new IllegalStateException("Ledger account " + bankAccount.accountId()
                        + " of " + bankAccount + " is no longer in the chart"));
    }

    /**
     * Checks {@code account} can have a bank account: active, and a bank, e-wallet or credit card
     * account other than cash on hand.
     *
     * @throws IllegalArgumentException if it cannot
     */
    public static void requireLinkable(Account account) {
        Objects.requireNonNull(account, "account");
        if (account.detailType() == DetailType.CashAndCashEquivalents.CASH_ON_HAND) {
            throw new IllegalArgumentException("Account " + account + " is cash on hand, not a bank account");
        }
        if (!STATEMENT_DETAILS.contains(account.detailType())) {
            throw new IllegalArgumentException("Account " + account + " is " + account.detailType().displayName()
                    + "; statements are imported only for accounts an outside party keeps: banks, e-wallets, cards,"
                    + " platform and payment processor balances, crypto and brokerage, loans");
        }
        if (!account.isActive()) {
            throw new IllegalArgumentException("Account " + account + " is inactive");
        }
    }

    private static void requireNotLinked(ChartOfAccounts chart, AccountId accountId, LinkedBankAccount linked) {
        Objects.requireNonNull(linked, "linked");
        linked.findByAccount(chart.id(), accountId)
                .ifPresent(b -> {
                    throw new IllegalStateException("Account " + accountId + " is already linked to " + b);
                });
    }
}
