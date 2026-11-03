package io.joshuasalcedo.accounting.test.simulation;

import io.joshuasalcedo.accounting.application.AccountingPorts;
import io.joshuasalcedo.accounting.domain.DomainClock;
import io.joshuasalcedo.accounting.domain.DomainEvent;
import io.joshuasalcedo.accounting.domain.DomainIds;
import io.joshuasalcedo.accounting.domain.EventPublisher;
import io.joshuasalcedo.accounting.domain.bank.BankTransactionEvent;
import io.joshuasalcedo.accounting.domain.bank.reconciliation.ReconciliationEvent;
import io.joshuasalcedo.accounting.domain.core.account.ChartOfAccountsEvent;
import io.joshuasalcedo.accounting.domain.core.journal.JournalEvent;
import io.joshuasalcedo.accounting.test.Databases;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.Map;
import java.util.Properties;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The simulation and benchmark. Not part of a normal build; run it with
 * {@code mvn test -pl accounting-test -am -Dgroups=simulation -DexcludedGroups=}, and size it with
 * {@code -Dsimulation.transactions=1000000}, {@code -Dsimulation.years=3},
 * {@code -Dsimulation.db=postgres}.
 */
@Tag("simulation")
class SimulationTest {

    private static final LocalDate START = LocalDate.of(2024, 1, 1);
    private static final long SEED = 42;

    /** Held here: the logging library forgets the level of a logger nobody holds on to. */
    private static final java.util.logging.Logger LIBRARY_LOG = java.util.logging.Logger.getLogger("io.joshuasalcedo.accounting");

    @BeforeAll
    static void quietLogs() {
        // every change logs at INFO; across thousands of transactions that floods the output
        LIBRARY_LOG.setLevel(Boolean.getBoolean("simulation.verbose") ? java.util.logging.Level.INFO : java.util.logging.Level.WARNING);
    }

    @AfterEach
    void backToRealTimeAndIds() {
        DomainClock.reset();
        DomainIds.reset();
    }

    @Test
    void aBusinessLivesThroughItsBankFeedsAndTheBooksHoldEveryMonth() {
        long size = Long.getLong("simulation.transactions", 20_000);
        int years = Integer.getInteger("simulation.years", 3);
        Map<Class<?>, Long> events = new ConcurrentHashMap<>();

        SimulatedBusiness.Result result = run(Databases.chosen(), size, years, counting(events));
        System.out.println(result.report());
        System.out.println("  events published:");
        events.entrySet().stream().sorted(Map.Entry.comparingByKey((a, b) -> a.getSimpleName().compareTo(b.getSimpleName())))
                .forEach(e -> System.out.printf("    %-32s %d%n", e.getKey().getSimpleName(), e.getValue()));

        assertThat(result.transactions()).isEqualTo(size);
        assertThat(events.get(BankTransactionEvent.BankTransactionImported.class)).isEqualTo(size);
        assertThat(events.get(ReconciliationEvent.ReconciliationCompleted.class)).isEqualTo(3L * result.months());
        assertThat(events.get(ChartOfAccountsEvent.BooksClosed.class)).isEqualTo((long) result.months());
        assertThat(events.get(JournalEvent.EntryPosted.class)).isPositive();
    }

    @Test
    void theSameSeedAlwaysMakesTheSameBooks() {
        SimulatedBusiness.Result first = run(Databases.h2(), 3_000, 1, event -> { });
        SimulatedBusiness.Result second = run(Databases.h2(), 3_000, 1, event -> { });

        assertThat(second.fingerprint()).isEqualTo(first.fingerprint());
        assertThat(second.transactions()).isEqualTo(first.transactions());
    }

    // ---- helpers

    private static SimulatedBusiness.Result run(Properties database, long transactions, int years, EventPublisher publisher) {
        AtomicLong counter = new AtomicLong();
        DomainIds.use(() -> new UUID(0x5EED_0000_0000_0000L, counter.incrementAndGet()));
        SimClock clock = new SimClock(START);
        DomainClock.use(clock);
        AccountingPorts ports = Databases.connect(database, publisher, SimulatedBusiness.rates());
        return new SimulatedBusiness(ports, clock, SEED, START, transactions, years).run();
    }

    private static EventPublisher counting(Map<Class<?>, Long> counts) {
        return (DomainEvent event) -> counts.merge(event.getClass(), 1L, Long::sum);
    }
}
