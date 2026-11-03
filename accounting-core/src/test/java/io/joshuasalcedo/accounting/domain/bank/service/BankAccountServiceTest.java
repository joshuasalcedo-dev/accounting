package io.joshuasalcedo.accounting.domain.bank.service;

import io.joshuasalcedo.accounting.domain.core.money.FiatCurrency;
import io.joshuasalcedo.accounting.application.DefaultChartOfAccounts;
import io.joshuasalcedo.accounting.domain.CreatedEvent;
import io.joshuasalcedo.accounting.domain.DomainEvent;
import io.joshuasalcedo.accounting.domain.UpdatedEvent;
import io.joshuasalcedo.accounting.domain.bank.BankAccountEvent;
import io.joshuasalcedo.accounting.domain.bank.BankAccountEventPublisher;
import io.joshuasalcedo.accounting.domain.bank.BankAccountRepository;
import io.joshuasalcedo.accounting.domain.bank.entity.BankAccount;
import io.joshuasalcedo.accounting.domain.bank.entity.BankAccountId;
import io.joshuasalcedo.accounting.domain.core.account.Account;
import io.joshuasalcedo.accounting.domain.core.account.AccountId;
import io.joshuasalcedo.accounting.domain.core.account.ChartOfAccounts;
import io.joshuasalcedo.accounting.domain.core.account.ChartOfAccountsEvent;
import io.joshuasalcedo.accounting.domain.core.account.ChartOfAccountsEventPublisher;
import io.joshuasalcedo.accounting.domain.core.account.ChartOfAccountsId;
import io.joshuasalcedo.accounting.domain.core.account.ChartOfAccountsRepository;
import io.joshuasalcedo.accounting.domain.core.account.DetailType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class BankAccountServiceTest {

    private static final FiatCurrency PHP = FiatCurrency.PHP;
    private static final FiatCurrency USD = FiatCurrency.USD;
    private static final AccountId BANK = new AccountId("10200");
    private static final AccountId BDO = new AccountId("10210");
    private static final AccountId USD_SAVINGS = new AccountId("10220");

    private final InMemoryCharts charts = new InMemoryCharts();
    private final InMemoryBankAccounts bankAccounts = new InMemoryBankAccounts();
    private final List<DomainEvent> published = new ArrayList<>();
    private final BankAccountService service = new BankAccountService(
            charts, new RecordingChartEvents(published), bankAccounts, new RecordingBankEvents(published));
    private ChartOfAccounts chart;

    @BeforeEach
    void setUp() {
        chart = DefaultChartOfAccounts.create(PHP);
        chart.addUnder(BANK, Account.create(BDO, DetailType.CashAndCashEquivalents.SAVINGS, "BDO Savings", PHP));
        chart.enableCurrency(USD);
        chart.add(Account.create(USD_SAVINGS, DetailType.CashAndCashEquivalents.SAVINGS, "BDO Dollar Savings", USD));
        charts.save(chart);
        chart.pullEvents();
    }

    @Test
    void createsAndSavesABankAccountForABankLedgerAccount() {
        BankAccount bdo = service.create(chart.id(), BDO, "BDO Unibank", "Makati", "Joshua Salcedo", "1234");

        assertThat(bdo.isLinkedTo(chart.id(), BDO)).isTrue();
        assertThat(bankAccounts.findById(bdo.id())).contains(bdo);
        assertThat(bankAccounts.findByAccount(chart.id(), BDO)).contains(bdo);
    }

    @Test
    void publishesACreatedEventWithASnapshotAfterSaving() {
        BankAccount bdo = service.create(chart.id(), BDO, "BDO Unibank", "Makati", "Joshua Salcedo", "1234");
        bdo.changeBankName("Renamed later");

        assertThat(published).singleElement()
                .isInstanceOfSatisfying(BankAccountEvent.BankAccountCreated.class, e -> {
                    assertThat(e.id()).isEqualTo(bdo.id());
                    assertThat(e.snapshot().bankName()).isEqualTo("BDO Unibank"); // not the later change
                    assertThat(e.snapshot().accountId()).isEqualTo(BDO);
                });
        assertThat(published.getFirst()).isInstanceOf(CreatedEvent.class);
    }

    @Test
    void opensALedgerAccountAndItsBankAccountInOneStep() {
        AccountId bpi = new AccountId("10230");
        BankAccount opened = service.openBankAccount(chart.id(), BANK,
                Account.create(bpi, DetailType.CashAndCashEquivalents.TRANSACTION, "BPI Checking", PHP),
                "BPI", "Ortigas", "Joshua Salcedo", "4321");

        assertThat(chart.find(bpi)).hasValueSatisfying(a -> assertThat(a.parentId()).contains(BANK));
        assertThat(bankAccounts.findByAccount(chart.id(), bpi)).contains(opened);
        assertThat(published).hasSize(2);
        assertThat(published.get(0)).isInstanceOf(ChartOfAccountsEvent.AccountAdded.class);
        assertThat(published.get(1)).isInstanceOf(BankAccountEvent.BankAccountCreated.class);
    }

    @Test
    void openingChangesNothingIfAnyCheckFails() {
        AccountId bpi = new AccountId("10230");
        Account checking = Account.create(bpi, DetailType.CashAndCashEquivalents.TRANSACTION, "BPI Checking", PHP);

        assertThatThrownBy(() -> service.openBankAccount(chart.id(), BANK, checking, "BPI", null, "J", "12345678"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.openBankAccount(chart.id(), new AccountId("21000"), checking, "BPI", null, "J", "4321"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.openBankAccount(chart.id(), BANK,
                Account.create(new AccountId("40500"), DetailType.Income.SALES_RETAIL, PHP), "BPI", null, "J", "4321"))
                .isInstanceOf(IllegalArgumentException.class);

        assertThat(chart.find(bpi)).isEmpty();
        assertThat(bankAccounts.all()).isEmpty();
        assertThat(published).isEmpty();
    }

    @Test
    void updatesDetailsAndPublishesAnUpdatedEvent() {
        BankAccount bdo = service.create(chart.id(), BDO, "BDO", "Makati", "Joshua Salcedo", "1234");
        published.clear();

        service.updateDetails(bdo.id(), "BDO Unibank", null, "Swaswa Inc.");

        assertThat(bankAccounts.findById(bdo.id())).hasValueSatisfying(b -> {
            assertThat(b.bankName()).isEqualTo("BDO Unibank");
            assertThat(b.branch()).isEmpty();
            assertThat(b.accountHolder()).isEqualTo("Swaswa Inc.");
        });
        assertThat(published).singleElement()
                .isInstanceOfSatisfying(BankAccountEvent.BankAccountUpdated.class,
                        e -> assertThat(e.snapshot().accountHolder()).isEqualTo("Swaswa Inc."));
        assertThat(published.getFirst()).isInstanceOf(UpdatedEvent.class);
    }

    @Test
    void updateWithTheSameDetailsPublishesNothing() {
        BankAccount bdo = service.create(chart.id(), BDO, "BDO", "Makati", "Joshua Salcedo", "1234");
        published.clear();

        service.updateDetails(bdo.id(), "BDO", " Makati ", "Joshua Salcedo");

        assertThat(published).isEmpty();
    }

    @Test
    void invalidUpdateChangesNothing() {
        BankAccount bdo = service.create(chart.id(), BDO, "BDO", "Makati", "Joshua Salcedo", "1234");
        published.clear();

        assertThatThrownBy(() -> service.updateDetails(bdo.id(), "BDO Unibank", null, " "))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.updateDetails(BankAccountId.newId(), "BDO", null, "J"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("does not exist");

        assertThat(bdo.bankName()).isEqualTo("BDO");
        assertThat(bdo.branch()).contains("Makati");
        assertThat(published).isEmpty();
    }

    @Test
    void currencyComesFromTheLedgerAccount() {
        BankAccount dollars = service.create(chart.id(), USD_SAVINGS, "BDO Unibank", null, "Joshua Salcedo", "5678");

        assertThat(service.ledgerAccount(dollars).currency()).isEqualTo(USD);
        assertThat(service.ledgerAccount(dollars).name()).isEqualTo("BDO Dollar Savings");
    }

    @Test
    void opensAnEWalletLikeGCash() {
        AccountId gcash = new AccountId("10400");
        BankAccount wallet = service.openBankAccount(chart.id(), null,
                Account.create(gcash, DetailType.CashAndCashEquivalents.E_WALLET, "GCash", PHP),
                "GCash", null, "Joshua Salcedo", "0917");

        Account ledgerAccount = service.ledgerAccount(wallet);
        assertThat(ledgerAccount.detailType()).isEqualTo(DetailType.CashAndCashEquivalents.E_WALLET);
        assertThat(ledgerAccount.type()).isEqualTo(io.joshuasalcedo.accounting.domain.core.account.AccountType.CASH_AND_CASH_EQUIVALENTS);
        assertThat(wallet.maskedNumber()).isEqualTo("**** 0917");
    }

    @Test
    void linksCreditCards() {
        BankAccount card = service.create(chart.id(), new AccountId("21000"), "BPI", null, "Joshua Salcedo", "9876");

        assertThat(service.ledgerAccount(card).detailType()).isEqualTo(DetailType.CreditCard.CREDIT_CARD);
    }

    @Test
    void refusesTheWrongKindOfAccount() {
        assertThatThrownBy(() -> service.create(chart.id(), new AccountId("40000"), "BDO", null, "J", "1234"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Income");
        assertThatThrownBy(() -> service.create(chart.id(), new AccountId("10100"), "BDO", null, "J", "1234"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("cash on hand");
        assertThat(bankAccounts.all()).isEmpty();
    }

    @Test
    void refusesMissingChartsAccountsAndInactiveAccounts() {
        assertThatThrownBy(() -> service.create(ChartOfAccountsId.newId(), BDO, "BDO", null, "J", "1234"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("does not exist");
        assertThatThrownBy(() -> service.create(chart.id(), new AccountId("10999"), "BDO", null, "J", "1234"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("not in the chart");

        chart.deactivate(USD_SAVINGS);
        assertThatThrownBy(() -> service.create(chart.id(), USD_SAVINGS, "BDO", null, "J", "1234"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("inactive");
    }

    @Test
    void allowsOnlyOneBankAccountPerLedgerAccount() {
        service.create(chart.id(), BDO, "BDO Unibank", null, "Joshua Salcedo", "1234");

        assertThatThrownBy(() -> service.create(chart.id(), BDO, "BDO Unibank", null, "Joshua Salcedo", "4321"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("already linked");
        assertThat(bankAccounts.all()).hasSize(1);
    }

    // ---- in-memory ports

    private record RecordingBankEvents(List<DomainEvent> published) implements BankAccountEventPublisher {
        @Override public void bankAccountCreated(BankAccountEvent.BankAccountCreated e) { published.add(e); }
        @Override public void bankAccountUpdated(BankAccountEvent.BankAccountUpdated e) { published.add(e); }
    }

    private record RecordingChartEvents(List<DomainEvent> published) implements ChartOfAccountsEventPublisher {
        @Override public void accountAdded(ChartOfAccountsEvent.AccountAdded e) { published.add(e); }
        @Override public void accountRemoved(ChartOfAccountsEvent.AccountRemoved e) { published.add(e); }
        @Override public void accountRenamed(ChartOfAccountsEvent.AccountRenamed e) { published.add(e); }
        @Override public void accountDeactivated(ChartOfAccountsEvent.AccountDeactivated e) { published.add(e); }
        @Override public void accountReactivated(ChartOfAccountsEvent.AccountReactivated e) { published.add(e); }
        @Override public void currencyEnabled(ChartOfAccountsEvent.CurrencyEnabled e) { published.add(e); }
        @Override public void currencyDisabled(ChartOfAccountsEvent.CurrencyDisabled e) { published.add(e); }
        @Override public void booksClosed(ChartOfAccountsEvent.BooksClosed e) { published.add(e); }
        @Override public void booksReopened(ChartOfAccountsEvent.BooksReopened e) { published.add(e); }
    }

    private static final class InMemoryCharts implements ChartOfAccountsRepository {
        private final Map<ChartOfAccountsId, ChartOfAccounts> store = new HashMap<>();

        @Override public void save(ChartOfAccounts chart) { store.put(chart.id(), chart); }
        @Override public Optional<ChartOfAccounts> findById(ChartOfAccountsId id) { return Optional.ofNullable(store.get(id)); }
    }

    private static final class InMemoryBankAccounts implements BankAccountRepository {
        private final Map<BankAccountId, BankAccount> store = new HashMap<>();

        @Override public void save(BankAccount account) { store.put(account.id(), account); }
        @Override public Optional<BankAccount> findById(BankAccountId id) { return Optional.ofNullable(store.get(id)); }

        @Override
        public Optional<BankAccount> findByAccount(ChartOfAccountsId chartId, AccountId accountId) {
            return store.values().stream().filter(b -> b.isLinkedTo(chartId, accountId)).findFirst();
        }

        @Override
        public List<BankAccount> findByChart(ChartOfAccountsId chartId) {
            return store.values().stream().filter(b -> b.chartId().equals(chartId)).toList();
        }

        List<BankAccount> all() { return List.copyOf(store.values()); }
    }
}
