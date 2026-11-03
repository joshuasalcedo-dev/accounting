package io.joshuasalcedo.accounting.domain.core.account;

import io.joshuasalcedo.accounting.domain.DomainClock;
import io.joshuasalcedo.accounting.domain.core.money.Currency;
import io.joshuasalcedo.accounting.domain.core.money.FiatCurrency;
import io.joshuasalcedo.accounting.domain.Aggregate;

import java.time.LocalDate;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Every account one set of books uses. All changes to accounts go through here, so ids stay
 * unique and every change records an event.
 *
 * <p>The books are kept in one base currency, a fiat currency fixed when the chart is created;
 * every report is in it. An account may be kept in another currency, fiat or crypto, once that
 * currency is enabled.
 *
 * <p>The books can be closed through a date: no journal entry dated on or before it can be posted.
 */
public final class ChartOfAccounts extends Aggregate<ChartOfAccountsId, ChartOfAccountsEvent> {

    private final FiatCurrency baseCurrency;
    private final Set<Currency> currencies = new LinkedHashSet<>();
    private final Map<AccountId, Account> accounts = new HashMap<>();
    private LocalDate closedThrough; // null while every period is open

    private ChartOfAccounts(ChartOfAccountsId id, FiatCurrency baseCurrency) {
        super(id);
        this.baseCurrency = Objects.requireNonNull(baseCurrency, "baseCurrency");
        if (baseCurrency.isUnknown()) {
            throw new IllegalArgumentException("The base currency must be a real currency, not " + baseCurrency);
        }
        currencies.add(baseCurrency);
    }

    /** A new, empty chart kept in {@code baseCurrency}. The base currency can never change. */
    public static ChartOfAccounts create(FiatCurrency baseCurrency) {
        return create(ChartOfAccountsId.newId(), baseCurrency);
    }

    /**
     * A new, empty chart with a known id, e.g. one set in the application's configuration so the
     * same books are found again on every start.
     */
    public static ChartOfAccounts create(ChartOfAccountsId id, FiatCurrency baseCurrency) {
        return new ChartOfAccounts(Objects.requireNonNull(id, "id"), baseCurrency);
    }

    // ---- currencies

    /** Lets accounts use {@code currency}. Does nothing if it is already enabled. */
    public void enableCurrency(Currency currency) {
        Objects.requireNonNull(currency, "currency");
        if (currency.isUnknown()) {
            throw new IllegalArgumentException("Cannot enable " + currency);
        }
        if (currencies.add(currency)) {
            recordEvent(new ChartOfAccountsEvent.CurrencyEnabled(id(), currency, DomainClock.now()));
        }
    }

    /**
     * Stops accounts using {@code currency}. Does nothing if it is not enabled.
     *
     * @throws IllegalStateException if it is the base currency or an account still uses it
     */
    public void disableCurrency(Currency currency) {
        Objects.requireNonNull(currency, "currency");
        if (currency.equals(baseCurrency)) {
            throw new IllegalStateException("The base currency " + currency.code() + " cannot be disabled");
        }
        if (!currencies.contains(currency)) return;
        if (accounts.values().stream().anyMatch(a -> a.currency().equals(currency))) {
            throw new IllegalStateException("Currency " + currency.code() + " is still used by an account");
        }
        currencies.remove(currency);
        recordEvent(new ChartOfAccountsEvent.CurrencyDisabled(id(), currency, DomainClock.now()));
    }

    // ---- closed periods

    /**
     * Closes the books through {@code date}: no entry dated on or before it can be posted.
     *
     * @throws IllegalArgumentException if they are already closed through that date or later
     */
    public void closeBooksThrough(LocalDate date) {
        Objects.requireNonNull(date, "date");
        if (closedThrough != null && !date.isAfter(closedThrough)) {
            throw new IllegalArgumentException("The books are already closed through " + closedThrough
                    + "; use reopenBooks to move the date back");
        }
        closedThrough = date;
        recordEvent(new ChartOfAccountsEvent.BooksClosed(id(), date, DomainClock.now()));
    }

    /**
     * Reopens closed periods, so the books are closed only through {@code closedThrough}, or not at
     * all if it is null.
     *
     * @throws IllegalStateException    if no period is closed
     * @throws IllegalArgumentException if {@code closedThrough} is not earlier than the current date
     */
    public void reopenBooks(LocalDate closedThrough) {
        if (this.closedThrough == null) {
            throw new IllegalStateException("No period is closed");
        }
        if (closedThrough != null && !closedThrough.isBefore(this.closedThrough)) {
            throw new IllegalArgumentException("Reopening must move the date back from " + this.closedThrough
                    + ", not to " + closedThrough);
        }
        this.closedThrough = closedThrough;
        recordEvent(new ChartOfAccountsEvent.BooksReopened(id(), closedThrough, DomainClock.now()));
    }

    /**
     * A free code for a new top-level account of {@code type}: the next round hundred after the
     * highest code of that type in use (e.g. 40400 after 40300), or else the first free one.
     *
     * @throws IllegalStateException if the type's range is full
     */
    public AccountId nextFreeId(AccountType type) {
        Objects.requireNonNull(type, "type");
        int highest = accounts.keySet().stream().mapToInt(id -> Integer.parseInt(id.value()))
                .filter(code -> code >= type.firstCode() && code <= type.lastCode())
                .max().orElse(type.firstCode() - 100);
        int next = (highest / 100 + 1) * 100;
        if (next >= type.firstCode() && next <= type.lastCode() && isFree(next)) {
            return new AccountId(String.valueOf(next));
        }
        for (int step : new int[]{100, 10, 1}) {
            for (int code = type.firstCode(); code <= type.lastCode(); code += step) {
                if (isFree(code)) {
                    return new AccountId(String.valueOf(code));
                }
            }
        }
        throw new IllegalStateException("Every code for " + type.displayName() + " is in use");
    }

    /**
     * A free code for a new account under {@code parentId}: the parent's code plus 10, 20, ... in
     * the parent's hundred (e.g. 40010 under 40000), or else any free code of the parent's type.
     */
    public AccountId nextFreeIdUnder(AccountId parentId) {
        Account parent = require(parentId);
        int code = Integer.parseInt(parent.id().value());
        int hundredEnds = code - code % 100 + 99;
        for (int step : new int[]{10, 1}) {
            for (int candidate = code + step; candidate <= hundredEnds; candidate += step) {
                if (isFree(candidate) && parent.type().accepts(new AccountId(String.valueOf(candidate)))) {
                    return new AccountId(String.valueOf(candidate));
                }
            }
        }
        return nextFreeId(parent.type());
    }

    private boolean isFree(int code) {
        return !accounts.containsKey(new AccountId(String.valueOf(code)));
    }

    /** Whether {@code date} falls in a closed period. */
    public boolean isClosed(LocalDate date) {
        return closedThrough != null && !date.isAfter(closedThrough);
    }

    /** The last closed day, if any period is closed. */
    public Optional<LocalDate> closedThrough() {
        return Optional.ofNullable(closedThrough);
    }

    // ---- changes

    /** Adds a top-level account. Rejects an id already in the chart. */
    public void add(Account account) {
        Objects.requireNonNull(account, "account");
        if (account.parentId().isPresent()) {
            throw new IllegalArgumentException("Use addUnder to add account " + account.id() + " under a parent");
        }
        store(account);
    }

    /**
     * Adds {@code child} under {@code parentId}. The parent must have the same account type and
     * currency, as in QuickBooks.
     */
    public void addUnder(AccountId parentId, Account child) {
        Objects.requireNonNull(child, "child");
        Account parent = require(parentId);
        if (!parent.isActive() && child.isActive()) {
            throw new IllegalStateException("Account " + parentId + " is inactive; reactivate it before adding "
                    + "an active account under it");
        }
        if (parent.type() != child.type()) {
            throw new IllegalArgumentException("Account " + child.id() + " is " + child.type().displayName()
                    + " but its parent " + parentId + " is " + parent.type().displayName());
        }
        if (!parent.currency().equals(child.currency())) {
            throw new IllegalArgumentException("Account " + child.id() + " is in " + child.currency()
                    + " but its parent " + parentId + " is in " + parent.currency());
        }
        store(child.withParent(parentId));
    }

    private void store(Account account) {
        if (!currencies.contains(account.currency())) {
            throw new IllegalArgumentException("Account " + account.id() + " is in " + account.currency().code()
                    + ", which is not enabled in this chart; enable it first");
        }
        if (accounts.containsKey(account.id())) {
            throw new IllegalArgumentException("Account " + account.id() + " is already in the chart");
        }
        accounts.put(account.id(), account);
        recordEvent(new ChartOfAccountsEvent.AccountAdded(id(), account.id(), account.category(),
                account.name(), account.currency(), account.parentId().orElse(null),
                DomainClock.now()));
    }

    /**
     * Removes an account, if {@code validator} allows it.
     *
     * @throws IllegalArgumentException if the account is not in the chart
     * @throws IllegalStateException if the account has children or the validator refuses
     */
    public void remove(AccountId accountId, AccountValidator validator) {
        Objects.requireNonNull(validator, "validator");
        require(accountId);
        if (!children(accountId).isEmpty()) {
            throw new IllegalStateException("Account " + accountId + " still has child accounts");
        }
        if (!validator.canDelete(id(), accountId)) {
            throw new IllegalStateException("Account " + accountId + " cannot be deleted");
        }
        accounts.remove(accountId);
        recordEvent(new ChartOfAccountsEvent.AccountRemoved(id(), accountId, DomainClock.now()));
    }

    /** Renames an account. Does nothing if the name is unchanged. */
    public void rename(AccountId accountId, String newName) {
        Account account = require(accountId);
        if (account.name().equals(newName)) return;
        accounts.put(accountId, account.renamed(newName));
        recordEvent(new ChartOfAccountsEvent.AccountRenamed(id(), accountId, account.name(), newName, DomainClock.now()));
    }

    /**
     * Stops new postings to an account. Does nothing if it is already inactive.
     *
     * @throws IllegalStateException if it still has active child accounts
     */
    public void deactivate(AccountId accountId) {
        Account account = require(accountId);
        if (!account.isActive()) return;
        if (children(accountId).stream().anyMatch(Account::isActive)) {
            throw new IllegalStateException("Account " + accountId + " still has active child accounts");
        }
        accounts.put(accountId, account.deactivated());
        recordEvent(new ChartOfAccountsEvent.AccountDeactivated(id(), accountId, DomainClock.now()));
    }

    /**
     * Allows postings to an account again. Does nothing if it is already active.
     *
     * @throws IllegalStateException if its parent is inactive; reactivate the parent first
     */
    public void reactivate(AccountId accountId) {
        Account account = require(accountId);
        if (account.isActive()) return;
        account.parentId().map(this::require).filter(parent -> !parent.isActive()).ifPresent(parent -> {
            throw new IllegalStateException("Account " + accountId + " is under " + parent.id()
                    + ", which is inactive; reactivate the parent first");
        });
        accounts.put(accountId, account.reactivated());
        recordEvent(new ChartOfAccountsEvent.AccountReactivated(id(), accountId, DomainClock.now()));
    }

    private Account require(AccountId accountId) {
        Objects.requireNonNull(accountId, "accountId");
        Account account = accounts.get(accountId);
        if (account == null) {
            throw new IllegalArgumentException("Account " + accountId + " is not in the chart");
        }
        return account;
    }

    // ---- lookups, sorted by account id

    /** The currency the books are kept and reported in. Never changes. */
    public FiatCurrency baseCurrency() {
        return baseCurrency;
    }

    /** The currencies accounts may use, the base currency first. */
    public Set<Currency> currencies() {
        return java.util.Collections.unmodifiableSet(new LinkedHashSet<>(currencies));
    }

    public boolean isEnabled(Currency currency) {
        return currencies.contains(currency);
    }

    public Optional<Account> find(AccountId accountId) {
        return Optional.ofNullable(accounts.get(accountId));
    }

    public List<Account> accounts() {
        return accounts.values().stream()
                                .sorted(Comparator.comparing(a -> a.id().value()))
                .toList();
    }

    /** The accounts directly under {@code parentId}. */
    public List<Account> children(AccountId parentId) {
        return accounts().stream().filter(a -> a.parentId().filter(parentId::equals).isPresent()).toList();
    }

    /** The accounts with no parent. */
    public List<Account> topLevel() {
        return accounts().stream().filter(a -> a.parentId().isEmpty()).toList();
    }

    public List<Account> accounts(AccountCategory category) {
        return accounts().stream().filter(a -> a.category() == category).toList();
    }

    public List<Account> accounts(Currency currency) {
        return accounts().stream().filter(a -> a.currency().equals(currency)).toList();
    }

    /** All accounts grouped by their currency. */
    public Map<Currency, List<Account>> accountsByCurrency() {
        return accounts().stream().collect(Collectors.groupingBy(
                Account::currency, LinkedHashMap::new, Collectors.toUnmodifiableList()));
    }

    /** The currencies used by at least one account. */
    public List<Currency> currenciesInUse() {
        return List.copyOf(accountsByCurrency().keySet());
    }

    // ---- storage

    /**
     * Everything needed to store a chart and {@link #restore} it later.
     *
     * @param currencies    the enabled currencies, including the base currency
     * @param closedThrough null while every period is open
     * @param version       the stored version; see {@link #version()}
     */
    public record Snapshot(ChartOfAccountsId id, FiatCurrency baseCurrency, Set<Currency> currencies,
                           List<Account> accounts, LocalDate closedThrough, long version) {
        public Snapshot {
            currencies = java.util.Collections.unmodifiableSet(new LinkedHashSet<>(currencies));
            accounts = List.copyOf(accounts);
        }
    }

    public Snapshot snapshot() {
        return new Snapshot(id(), baseCurrency, currencies, accounts(), closedThrough, version());
    }

    /**
     * Rebuilds a stored chart, without recording events. Checks the stored state still follows the
     * chart's rules: unique ids, enabled currencies, and parents that exist with the same type and
     * currency and no loops.
     *
     * @throws IllegalArgumentException if it does not
     */
    public static ChartOfAccounts restore(Snapshot s) {
        Objects.requireNonNull(s, "snapshot");
        ChartOfAccounts chart = new ChartOfAccounts(s.id(), s.baseCurrency());
        chart.currencies.addAll(s.currencies());
        chart.closedThrough = s.closedThrough();
        chart.restoreVersion(s.version());
        for (Account account : s.accounts()) {
            if (!chart.currencies.contains(account.currency())) {
                throw new IllegalArgumentException("Stored account " + account.id() + " is in "
                        + account.currency().code() + ", which is not enabled");
            }
            if (chart.accounts.put(account.id(), account) != null) {
                throw new IllegalArgumentException("Stored chart has account " + account.id() + " twice");
            }
        }
        for (Account account : s.accounts()) {
            chart.requireValidParents(account);
        }
        return chart;
    }

    private void requireValidParents(Account account) {
        Set<AccountId> seen = new java.util.HashSet<>();
        Account current = account;
        while (current.parentId().isPresent()) {
            if (!seen.add(current.id())) {
                throw new IllegalArgumentException("Stored account " + account.id() + " is its own ancestor");
            }
            AccountId parentId = current.parentId().get();
            Account parent = accounts.get(parentId);
            if (parent == null) {
                throw new IllegalArgumentException("Stored account " + current.id() + " has parent " + parentId
                        + ", which is not in the chart");
            }
            if (parent.type() != current.type() || !parent.currency().equals(current.currency())) {
                throw new IllegalArgumentException("Stored account " + current.id()
                        + " does not have the same type and currency as its parent " + parentId);
            }
            if (current.isActive() && !parent.isActive()) {
                throw new IllegalArgumentException("Stored account " + current.id()
                        + " is active under inactive parent " + parentId);
            }
            current = parent;
        }
    }
}
