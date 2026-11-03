package io.joshuasalcedo.accounting.domain.bank.entity;

import io.joshuasalcedo.accounting.domain.core.account.AccountId;
import io.joshuasalcedo.accounting.domain.core.account.ChartOfAccountsId;

import java.util.Objects;
import java.util.Optional;

/**
 * The real-world bank or card account behind a ledger account: which bank, branch and holder,
 * and the last four digits of the number. The full account number is never kept.
 *
 * <p>It points at its ledger account by id ({@link #chartId} + {@link #accountId}) and never
 * holds the ledger account itself; look it up when needed, e.g. with
 * {@code BankAccountService.ledgerAccount}. Currency and the kind of account (savings, checking)
 * come from the ledger account, so they are not repeated here.
 */
public final class BankAccount {

    private final BankAccountId id;
    private final ChartOfAccountsId chartId;
    private final AccountId accountId;
    private final String lastFourDigits;
    private String bankName;
    private String branch; // null if not given
    private String accountHolder;

    private BankAccount(BankAccountId id, ChartOfAccountsId chartId, AccountId accountId, String bankName,
                        String branch, String accountHolder, String lastFourDigits) {
        this.id = Objects.requireNonNull(id, "id");
        this.chartId = Objects.requireNonNull(chartId, "chartId");
        this.accountId = Objects.requireNonNull(accountId, "accountId");
        this.bankName = requireText(bankName, "Bank name");
        this.branch = optionalText(branch);
        this.accountHolder = requireText(accountHolder, "Account holder");
        this.lastFourDigits = requireLastFour(lastFourDigits);
    }

    /**
     * A new bank account linked to ledger account {@code accountId} in {@code chartId}. Checks only
     * its own fields; whether the ledger account may be linked is checked by
     * {@code BankAccountService}, which is how bank accounts should be created.
     *
     * @param branch         the branch; may be null
     * @param lastFourDigits exactly four digits, the end of the real account or card number
     * @throws IllegalArgumentException if a field is blank or the digits are not four digits
     */
    public static BankAccount create(ChartOfAccountsId chartId, AccountId accountId, String bankName,
                                     String branch, String accountHolder, String lastFourDigits) {
        return new BankAccount(BankAccountId.newId(), chartId, accountId, bankName, branch,
                accountHolder, lastFourDigits);
    }

    // ---- changes

    /**
     * Changes all details at once. Checks every field before changing any, so nothing changes if
     * one is invalid.
     *
     * @param branch the new branch, or null to clear it
     */
    public void changeDetails(String bankName, String branch, String accountHolder) {
        String checkedBank = requireText(bankName, "Bank name");
        String checkedHolder = requireText(accountHolder, "Account holder");
        this.bankName = checkedBank;
        this.branch = optionalText(branch);
        this.accountHolder = checkedHolder;
    }

    public void changeBankName(String bankName) {
        this.bankName = requireText(bankName, "Bank name");
    }

    /** Sets the branch, or clears it with null. */
    public void changeBranch(String branch) {
        this.branch = optionalText(branch);
    }

    public void changeAccountHolder(String accountHolder) {
        this.accountHolder = requireText(accountHolder, "Account holder");
    }

    // ---- queries

    public BankAccountId id() { return id; }

    /** The chart of accounts the linked ledger account is in. */
    public ChartOfAccountsId chartId() { return chartId; }

    /** The linked ledger account. */
    public AccountId accountId() { return accountId; }

    public String bankName() { return bankName; }

    public Optional<String> branch() { return Optional.ofNullable(branch); }

    public String accountHolder() { return accountHolder; }

    public String lastFourDigits() { return lastFourDigits; }

    /** The number as it is safe to show, e.g. "**** 1234". */
    public String maskedNumber() { return "**** " + lastFourDigits; }

    /** Whether this is the bank account behind ledger account {@code accountId} in {@code chartId}. */
    public boolean isLinkedTo(ChartOfAccountsId chartId, AccountId accountId) {
        return this.chartId.equals(chartId) && this.accountId.equals(accountId);
    }

    // ---- snapshot

    /**
     * An unchangeable copy of a bank account at one moment, used as an event payload.
     *
     * @param branch null if none
     */
    public record Snapshot(BankAccountId id, ChartOfAccountsId chartId, AccountId accountId, String bankName,
                           String branch, String accountHolder, String lastFourDigits) {
    }

    public Snapshot snapshot() {
        return new Snapshot(id, chartId, accountId, bankName, branch, accountHolder, lastFourDigits);
    }

    /** Rebuilds a stored bank account, running the same checks as {@link #create}. */
    public static BankAccount restore(Snapshot s) {
        java.util.Objects.requireNonNull(s, "snapshot");
        return new BankAccount(s.id(), s.chartId(), s.accountId(), s.bankName(), s.branch(),
                s.accountHolder(), s.lastFourDigits());
    }

    // ---- identity

    @Override
    public boolean equals(Object o) {
        return o instanceof BankAccount other && id.equals(other.id);
    }

    @Override
    public int hashCode() {
        return id.hashCode();
    }

    @Override
    public String toString() {
        return bankName + " " + maskedNumber();
    }

    // ---- checks

    private static String requireText(String value, String field) {
        Objects.requireNonNull(value, field);
        String trimmed = value.strip();
        if (trimmed.isEmpty()) {
            throw new IllegalArgumentException(field + " must not be blank");
        }
        return trimmed;
    }

    private static String optionalText(String value) {
        if (value == null || value.isBlank()) return null;
        return value.strip();
    }

    private static String requireLastFour(String digits) {
        Objects.requireNonNull(digits, "lastFourDigits");
        if (!digits.matches("[0-9]{4}")) {
            throw new IllegalArgumentException("Keep only the last 4 digits of the account number, got: "
                    + (digits.length() > 4 ? digits.length() + " characters" : digits));
        }
        return digits;
    }
}
