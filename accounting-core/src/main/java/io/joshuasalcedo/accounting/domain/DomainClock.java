package io.joshuasalcedo.accounting.domain;

import java.time.Clock;
import java.time.Instant;
import java.util.Objects;

/**
 * Where the domain reads the current time, e.g. for when an event occurred. It is the system
 * clock unless replaced, so tests (or an application with its own clock) can control time.
 */
public final class DomainClock {

    private static volatile Clock clock = Clock.systemUTC();

    private DomainClock() {
    }

    public static Instant now() {
        return clock.instant();
    }

    /** Uses {@code clock} from now on, e.g. {@code Clock.fixed(...)} in a test. */
    public static void use(Clock clock) {
        DomainClock.clock = Objects.requireNonNull(clock, "clock");
    }

    /** Goes back to the system clock. */
    public static void reset() {
        clock = Clock.systemUTC();
    }
}
